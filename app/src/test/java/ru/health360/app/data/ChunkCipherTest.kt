package ru.health360.app.data
import org.junit.Assert.*
import org.junit.Test
import java.io.*

class ChunkCipherTest {
    private val password = "test password"
    @Test fun multiFrameRoundTripAndTampering() {
        val data = ByteArray(190_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        ChunkCipher.encrypt(out, password) { it.write(data) }
        val encrypted = out.toByteArray()
        assertTrue(ChunkCipher.isNew(ByteArrayInputStream(encrypted)))
        fun decode(bytes: ByteArray, pass: String = password): ByteArray {
            var read = ByteArray(0)
            ChunkCipher.decrypt(ByteArrayInputStream(bytes), pass) { read = it.readBytes() }
            return read
        }
        assertArrayEquals(data, decode(encrypted))
        assertTrue(runCatching { decode(encrypted.copyOf(encrypted.size - 1)) }.isFailure)
        assertTrue(runCatching { decode(encrypted + byteArrayOf(1)) }.isFailure)
        assertTrue(runCatching { decode(encrypted, "wrong pass") }.isFailure)
        encrypted[55] = (encrypted[55].toInt() xor 1).toByte()
        assertTrue(runCatching { decode(encrypted) }.isFailure)
    }
}
