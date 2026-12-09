package ru.health360.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.DatabaseKeyEnvelope
import java.io.File
import java.security.KeyStore
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DatabaseKeyEnvelopeTest {
    @Test fun reloadTamperMissingEnvelopeAndLostWrappingKey() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val directory = File(ctx.cacheDir, "key-envelope-test-$id").apply { check(mkdirs() || isDirectory) }
        val file = File(directory, "synthetic.key")
        val alias = "health-test-$id"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        var original: ByteArray? = null
        var loaded: ByteArray? = null
        try {
            val envelope = DatabaseKeyEnvelope(file, alias)
            original = envelope.loadOrCreate(false)
            assertEquals(32, original.size)
            val encoded = file.readBytes()
            assertEquals(1 + 12 + 32 + 16, encoded.size)
            assertFalse(encoded.asList().windowed(32).any { it == original!!.asList() })
            loaded = DatabaseKeyEnvelope(file, alias).loadOrCreate(true)
            assertArrayEquals(original, loaded)
            assertArrayEquals(encoded, file.readBytes())
            val tampered = encoded.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
            file.writeBytes(tampered)
            assertTrue(runCatching { envelope.loadOrCreate(true) }.isFailure)
            assertArrayEquals(tampered, file.readBytes())
            file.writeBytes(encoded.copyOf(12))
            assertTrue(runCatching { envelope.loadOrCreate(false) }.isFailure)
            assertTrue(file.delete())
            assertTrue(runCatching { envelope.loadOrCreate(true) }.isFailure)
            assertFalse(file.exists())
            file.writeBytes(encoded)
            store.deleteEntry(alias)
            assertTrue(runCatching { envelope.loadOrCreate(true) }.isFailure)
            assertArrayEquals(encoded, file.readBytes())
        } finally {
            original?.fill(0)
            loaded?.fill(0)
            store.deleteEntry(alias)
            directory.deleteRecursively()
        }
    }
}
