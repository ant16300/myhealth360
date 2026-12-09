package ru.health360.app.data

import java.io.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** MZBACKUP3: authenticated independent frames, including an authenticated empty final frame. */
internal object ChunkCipher {
    private val magic = "MZBACKUP3".toByteArray(Charsets.US_ASCII)
    private const val chunkSize = 64 * 1024
    private val random = SecureRandom()
    fun matches(prefix: ByteArray) = prefix.contentEquals(magic)
    fun isNew(input: InputStream): Boolean {
        val prefix = ByteArray(magic.size)
        return try { DataInputStream(input).readFully(prefix); matches(prefix) } catch (_: EOFException) { false }
    }
    private fun key(password: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
        val bytes = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        return try { SecretKeySpec(bytes, "AES") } finally { bytes.fill(0) }
    }
    private fun frame(mode: Int, key: SecretKey, header: ByteArray, noncePrefix: ByteArray, counter: Int, size: Int): Cipher {
        require(counter >= 0)
        val index = ByteBuffer.allocate(4).putInt(counter).array()
        val length = ByteBuffer.allocate(4).putInt(size).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(128, noncePrefix + index))
            updateAAD(header + index + length)
        }
    }
    fun encrypt(output: OutputStream, password: String, write: (OutputStream) -> Unit) {
        require(password.length >= 8)
        val salt = ByteArray(16).also(random::nextBytes)
        val prefix = ByteArray(8).also(random::nextBytes)
        val header = magic + salt + prefix
        val key = key(password, salt)
        val target = DataOutputStream(output)
        target.write(header)
        val buffer = ByteArray(chunkSize)
        var used = 0
        var counter = 0
        fun emit() {
            target.writeInt(used)
            target.write(frame(Cipher.ENCRYPT_MODE, key, header, prefix, counter++, used).doFinal(buffer, 0, used))
            used = 0
        }
        val stream = object : OutputStream() {
            override fun write(b: Int) { buffer[used++] = b.toByte(); if (used == buffer.size) emit() }
            override fun write(b: ByteArray, off: Int, len: Int) {
                require(off >= 0 && len >= 0 && off <= b.size - len)
                var pos = off
                while (pos < off + len) {
                    val n = minOf(buffer.size - used, off + len - pos)
                    b.copyInto(buffer, used, pos, pos + n); used += n; pos += n
                    if (used == buffer.size) emit()
                }
            }
        }
        try {
            write(stream)
            if (used != 0) emit()
            emit() // authenticated terminator only after successful writing
            target.flush()
        } finally { buffer.fill(0) }
    }
    fun decrypt(input: InputStream, password: String, read: (InputStream) -> Unit) {
        val source = DataInputStream(input)
        val header = ByteArray(magic.size + 16 + 8)
        source.readFully(header)
        require(matches(header.copyOfRange(0, magic.size))) { "Неизвестный формат копии" }
        val salt = header.copyOfRange(magic.size, magic.size + 16)
        val prefix = header.copyOfRange(magic.size + 16, header.size)
        val key = key(password, salt)
        var counter = 0
        var buffer = ByteArray(0)
        var pos = 0
        var ended = false
        fun ready(): Boolean {
            if (pos < buffer.size) return true
            if (ended) return false
            buffer.fill(0)
            val length = source.readInt()
            require(length in 0..chunkSize)
            val cipher = ByteArray(length + 16)
            source.readFully(cipher)
            buffer = frame(Cipher.DECRYPT_MODE, key, header, prefix, counter++, length).doFinal(cipher)
            pos = 0
            if (length == 0) {
                require(source.read() == -1) { "Лишние данные после конца копии" }
                ended = true
                return false
            }
            return true
        }
        val stream = object : InputStream() {
            override fun read(): Int = if (ready()) buffer[pos++].toInt() and 255 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                require(off >= 0 && len >= 0 && off <= b.size - len)
                if (len == 0) return 0
                if (!ready()) return -1
                val count = minOf(len, buffer.size - pos)
                buffer.copyInto(b, off, pos, pos + count); pos += count
                return count
            }
        }
        try {
            read(stream)
            require(stream.read() == -1 && ended) { "Копия не завершена или содержит лишние данные" }
        } finally { buffer.fill(0) }
    }
}
