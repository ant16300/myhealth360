package ru.health360.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.util.UUID

/** Synthetic proof only: the production Room database is not touched. */
@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionProofTest {
    @Test fun exportPreservesRowsAndVersionAndRejectsWrongPassword() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(ctx.cacheDir, "cipher-test-" + UUID.randomUUID()).apply { check(mkdirs() || isDirectory) { "Cannot create synthetic database directory" } }
        val plain = File(folder, "synthetic-plain.db")
        val encrypted = File(folder, "synthetic-encrypted.db")
        val password = UUID.randomUUID().toString() + UUID.randomUUID().toString()
        try {
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(plain, null).use { db ->
                db.execSQL("CREATE TABLE measurements (id INTEGER PRIMARY KEY AUTOINCREMENT, value REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("INSERT INTO measurements(id,value,note) VALUES (42,129,'synthetic example')")
                db.version = 3
            }
            System.loadLibrary("sqlcipher")
            SQLiteDatabase.openOrCreateDatabase(encrypted, password, null, null, null).use { db ->
                db.execSQL("ATTACH DATABASE ? AS plain KEY ''", arrayOf<Any>(plain.absolutePath))
                db.rawQuery("SELECT sqlcipher_export('main','plain')", emptyArray<String>()).use { assertTrue(it.moveToFirst()) }
                db.execSQL("PRAGMA user_version=3")
                db.execSQL("DETACH DATABASE plain")
            }
            assertFalse(encrypted.inputStream().use { input -> ByteArray(16).also { input.read(it) } }.contentEquals("SQLite format 3\u0000".toByteArray()))
            SQLiteDatabase.openOrCreateDatabase(encrypted, password, null, null, null).use { db ->
                assertEquals(3, db.version)
                db.rawQuery("PRAGMA integrity_check", emptyArray<String>()).use { cursor ->
                    assertTrue(cursor.moveToFirst()); assertEquals("ok", cursor.getString(0))
                }
                db.rawQuery("SELECT id,value,note FROM measurements", emptyArray<String>()).use { cursor ->
                    assertTrue(cursor.moveToFirst()); assertEquals(42L,cursor.getLong(0))
                    assertEquals(129.0,cursor.getDouble(1),0.0); assertEquals("synthetic example",cursor.getString(2))
                    assertFalse(cursor.moveToNext())
                }
            }
            val wrongKeyCopy = File(folder, "wrong-key-copy.db")
            encrypted.copyTo(wrongKeyCopy)
            val wrongKeyRejected = runCatching {
                SQLiteDatabase.openOrCreateDatabase(wrongKeyCopy, "incorrect-test-password", null, null, null).use { db ->
                    db.rawQuery("SELECT count(*) FROM measurements", emptyArray<String>()).use { it.moveToFirst() }
                }
            }.isFailure
            assertTrue(wrongKeyRejected)
            android.database.sqlite.SQLiteDatabase.openDatabase(plain.absolutePath,null,android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { db ->
                assertEquals(3,db.version)
                db.rawQuery("SELECT id FROM measurements",null).use { assertTrue(it.moveToFirst()); assertEquals(42L,it.getLong(0)) }
            }
        } finally { folder.deleteRecursively() }
    }
}
