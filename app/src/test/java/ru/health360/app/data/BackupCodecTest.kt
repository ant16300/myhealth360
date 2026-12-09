package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test

class BackupCodecTest {
    private val json = """{"formatVersion":1,"exportedAt":1,"measurements":[],"medicines":[],"reminders":[],"intakes":[]}"""
    @Test fun encryptedRoundTrip() {
        val bytes = BackupCodec.encrypt(json, "correct password")
        assertTrue(BackupCodec.isEncrypted(bytes))
        assertEquals(json, BackupCodec.decrypt(bytes, "correct password"))
        assertFalse(bytes.contentEquals(BackupCodec.encrypt(json, "correct password")))
    }
    @Test fun wrongPasswordAndTamperingRejected() {
        val bytes = BackupCodec.encrypt(json, "correct password")
        assertTrue(runCatching { BackupCodec.decrypt(bytes, "wrong password") }.isFailure)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertTrue(runCatching { BackupCodec.decrypt(bytes, "correct password") }.isFailure)
    }
    @Test fun malformedOrPartialBackupRejected() {
        assertTrue(BackupCodec.parse(json).measurements.isEmpty())
        assertTrue(runCatching { BackupCodec.parse("""{"formatVersion":1}""") }.isFailure)
        assertTrue(runCatching { BackupCodec.parse(json.replace("\"reminders\":[]", "\"reminders\":[{}]")) }.isFailure)
    }
}
