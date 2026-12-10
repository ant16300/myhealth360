package ru.health360.app.data

import android.database.sqlite.SQLiteDatabase as PlainDatabase
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherDatabase
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Experimental pre-Room migration. Call only while no Room connection is open.
 * A committed destination always takes precedence over the plaintext source;
 * never fall back to stale plaintext if the encrypted file cannot be opened.
 * The caller is responsible for a verified Room open before deleting the source.
 */
internal object DatabaseCipherMigration {
    private val lock = Any()
    private val tableName = Regex("[A-Za-z_][A-Za-z0-9_]*")

    fun prepare(source: File, destination: File, envelope: DatabaseKeyEnvelope,
                beforeCommit: () -> Unit = {}): ByteArray =
        prepareFreshAware(source, destination, envelope, false, beforeCommit)

    fun prepareFreshAware(source: File, destination: File, envelope: DatabaseKeyEnvelope,
                         allowUncommittedEmpty: Boolean, beforeCommit: () -> Unit = {}): ByteArray = synchronized(lock) {
        require(source.canonicalFile != destination.canonicalFile)
        require(source.canonicalFile.parentFile == destination.canonicalFile.parentFile)
        val parent = requireNotNull(destination.parentFile)
        check(parent.isDirectory || parent.mkdirs())
        val pending = File(parent, destination.name + ".pending")
        val key = envelope.loadOrCreate(destination.exists() || pending.exists())
        try {
            System.loadLibrary("sqlcipher")
            if (destination.exists()) {
                // A process interrupted during first creation may leave an empty
                // SQLite file. Reuse the authenticated existing key and let Room
                // initialize that file only when nothing could contain diary data.
                // No file is deleted and no missing key is regenerated.
                if (allowUncommittedEmpty && destination.isFile && destination.length() == 0L &&
                    !source.exists() && !pending.exists() &&
                    listOf(source, destination, pending).all { file ->
                        listOf("-wal", "-shm", "-journal").none { File(file.path + it).exists() }
                    }) return@synchronized key
                verify(destination, key)
                return@synchronized key
            }
            // No destination means a pending candidate was never committed.
            // Do not discard it if the source itself has disappeared.
            if (pending.exists()) {
                check(source.isFile) { "Uncommitted database without source" }
                deletePending(pending)
            }
            if (!source.exists()) {
                check(!File(source.path + "-wal").exists() && !File(source.path + "-journal").exists()) {
                    "Database sidecars without source"
                }
                // Fresh installation: the caller may create the encrypted Room database.
                return@synchronized key
            }
            check(source.isFile)
            PlainDatabase.openDatabase(source.absolutePath, null, PlainDatabase.OPEN_READWRITE,
                android.database.DatabaseErrorHandler { throw IllegalStateException("Source database damaged; preserving original") }).use { db ->
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cur ->
                    check(cur.moveToFirst() && cur.getInt(0) == 0) { "Source WAL busy" }
                }
                db.rawQuery("PRAGMA integrity_check", null).use { cur ->
                    check(cur.moveToFirst() && cur.getString(0) == "ok" && !cur.moveToNext()) { "Source integrity failure" }
                }
            }
            CipherDatabase.openOrCreateDatabase(pending, key, null, preserveOnCorruption, null).use { db ->
                db.rawQuery("PRAGMA journal_mode=DELETE", emptyArray<String>()).use { it.moveToFirst() }
                db.execSQL("ATTACH DATABASE ? AS plain KEY ''", arrayOf<Any>(source.absolutePath))
                try {
                    val version = db.rawQuery("PRAGMA plain.user_version", emptyArray<String>()).use { c ->
                        check(c.moveToFirst()); c.getInt(0)
                    }
                    check(version in 1..3) { "Unsupported source schema" }
                    db.rawQuery("SELECT sqlcipher_export('main','plain')", emptyArray<String>()).use { check(it.moveToFirst()) }
                    db.execSQL("PRAGMA user_version=$version")
                    val tables = db.rawQuery("SELECT name FROM plain.sqlite_master WHERE type='table' ORDER BY name", emptyArray<String>()).use { c ->
                        buildList { while (c.moveToNext()) add(c.getString(0)) }
                    }
                    val actualTables = db.rawQuery("SELECT name FROM main.sqlite_master WHERE type='table' ORDER BY name", emptyArray<String>()).use { c ->
                        buildList { while (c.moveToNext()) add(c.getString(0)) }
                    }
                    check(tables == actualTables && "measurements" in tables && "room_master_table" in tables)
                    for (table in tables) {
                        check(tableName.matches(table))
                        val name = "\"$table\""
                        db.rawQuery("SELECT (SELECT count(*) FROM plain.$name), (SELECT count(*) FROM main.$name)", emptyArray<String>()).use { c ->
                            check(c.moveToFirst() && c.getLong(0) == c.getLong(1)) { "Row count mismatch: $table" }
                        }
                        for ((left, right) in listOf("plain" to "main", "main" to "plain")) {
                            db.rawQuery("SELECT * FROM $left.$name EXCEPT SELECT * FROM $right.$name LIMIT 1", emptyArray<String>()).use { c ->
                                check(!c.moveToFirst()) { "Content mismatch: $table" }
                            }
                        }
                    }
                } finally { db.execSQL("DETACH DATABASE plain") }
            }
            verify(pending, key)
            check(!File(pending.path + "-wal").exists() && !File(pending.path + "-journal").exists()) { "Uncommitted sidecars" }
            RandomAccessFile(pending, "rw").use { it.fd.sync() }
            beforeCommit()
            check(!destination.exists()) { "Destination appeared during migration" }
            Files.move(pending.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            verify(destination, key)
            key
        } catch (e: Exception) {
            key.fill(0)
            throw e
        }
    }

    private fun deletePending(file: File) {
        for (suffix in listOf("-wal", "-shm", "-journal", "")) {
            val part = File(file.path + suffix)
            check(!part.exists() || part.delete()) { "Cannot remove uncommitted candidate" }
        }
    }

    private val preserveOnCorruption = net.zetetic.database.DatabaseErrorHandler { _, _ ->
        throw IllegalStateException("Encrypted database damaged; preserving original")
    }

    private fun verify(file: File, key: ByteArray) {
        check(file.isFile && file.length() > 0) { "Encrypted candidate missing" }
        CipherDatabase.openDatabase(file.absolutePath, key, null, CipherDatabase.OPEN_READONLY,
            preserveOnCorruption, null).use { db ->
            db.rawQuery("PRAGMA integrity_check", emptyArray<String>()).use { c ->
                check(c.moveToFirst() && c.getString(0) == "ok" && !c.moveToNext()) { "Encrypted integrity failure" }
            }
            db.rawQuery("SELECT count(*) FROM sqlite_master WHERE type='table' AND name='room_master_table'", emptyArray<String>()).use { c ->
                check(c.moveToFirst() && c.getInt(0) == 1) { "Room schema absent" }
            }
        }
    }
}
