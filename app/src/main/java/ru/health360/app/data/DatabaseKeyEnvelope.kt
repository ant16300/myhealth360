package ru.health360.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Experimental database-key envelope. No PIN, biometrics or user interaction.
 * The encrypted database is not opened by this class. Never silently replace a lost
 * key when an encrypted database or a damaged envelope already exists.
 */
internal class DatabaseKeyEnvelope(private val file: File, private val alias: String) {
    companion object {
        private const val FORMAT: Byte = 1
        private const val KEY_BYTES = 32
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val ENVELOPE_BYTES = 1 + IV_BYTES + KEY_BYTES + TAG_BITS / 8
        private val lock = Any()
        private val random = SecureRandom()
    }

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun wrappingKey(create: Boolean): SecretKey {
        val ks = store()
        val existing = ks.getKey(alias, null)
        if (existing != null) return existing as? SecretKey ?: error("Invalid wrapping key type")
        check(create && !ks.containsAlias(alias)) { "Database wrapping key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build())
            generateKey()
        }
    }

    /**
     * Caller must include all encrypted database candidates (including pending migration)
     * in encryptedDatabaseExists, and serialize database migration separately.
     * Returned bytes belong to caller and must be cleared after use.
     */
    fun loadOrCreate(encryptedDatabaseExists: Boolean): ByteArray = synchronized(lock) {
        val atomic = AtomicFile(file)
        val old = try {
            atomic.openRead().use { input ->
                val data = ByteArray(ENVELOPE_BYTES)
                var n = 0
                while (n < data.size) {
                    val read = input.read(data, n, data.size - n)
                    check(read > 0) { "Truncated database key envelope" }
                    n += read
                }
                check(input.read() == -1) { "Invalid database key envelope length" }
                data
            }
        } catch (e: java.io.FileNotFoundException) {
            // A legacy backup or failed atomic write is not evidence that the key is absent.
            check(!file.exists() && !File(file.path + ".bak").exists() &&
                !File(file.path + ".new").exists() && !encryptedDatabaseExists) {
                "Database key envelope unavailable"
            }
            null
        }
        if (old != null) {
            check(old[0] == FORMAT) { "Unsupported database key envelope" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(false), GCMParameterSpec(TAG_BITS, old.copyOfRange(1, 1 + IV_BYTES)))
            cipher.updateAAD(byteArrayOf(FORMAT))
            return@synchronized cipher.doFinal(old, 1 + IV_BYTES, old.size - 1 - IV_BYTES).also {
                check(it.size == KEY_BYTES)
            }
        }
        check(!encryptedDatabaseExists) { "Database key envelope missing" }
        val parent = requireNotNull(file.parentFile)
        check(parent.isDirectory || parent.mkdirs()) { "Cannot create key envelope directory" }
        val key = ByteArray(KEY_BYTES).also(random::nextBytes)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey(true))
            cipher.updateAAD(byteArrayOf(FORMAT))
            check(cipher.iv.size == IV_BYTES)
            val encrypted = byteArrayOf(FORMAT) + cipher.iv + cipher.doFinal(key)
            check(encrypted.size == ENVELOPE_BYTES)
            val stream = atomic.startWrite()
            try {
                stream.write(encrypted)
                atomic.finishWrite(stream)
            } catch (e: Exception) {
                atomic.failWrite(stream)
                throw e
            }
            // Verify persistence and authentication before allowing the database to be created.
            val persisted = atomic.readFully()
            check(persisted.contentEquals(encrypted)) { "Database key envelope not persisted" }
            key
        } catch (e: Exception) {
            key.fill(0)
            throw e
        }
    }
}
