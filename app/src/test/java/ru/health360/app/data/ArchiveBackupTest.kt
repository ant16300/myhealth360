package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test

class ArchiveBackupTest {
    private val doc = BackupDocument("Анализ.pdf", "application/pdf", 1, "Текст", "JVBERg==")
    @Test fun validatesDocuments() {
        ArchiveBackup.validate(listOf(doc))
        assertTrue(runCatching { ArchiveBackup.validate(listOf(doc.copy(contentBase64 = "!!!"))) }.isFailure)
        assertTrue(runCatching { ArchiveBackup.validate(listOf(doc.copy(mimeType = "application/vnd.android.package-archive"))) }.isFailure)
        assertTrue(runCatching { ArchiveBackup.validate(listOf(doc.copy(title = ""))) }.isFailure)
    }
    @Test fun versionTwoRequiresArchiveAndLegacyDoesNot() {
        val fields = """"measurements":[],"medicines":[],"reminders":[],"intakes":[]"""
        assertNull(BackupCodec.parse("""{"formatVersion":1,$fields}""").archive)
        assertTrue(runCatching { BackupCodec.parse("""{"formatVersion":2,$fields}""") }.isFailure)
        assertEquals(0, BackupCodec.parse("""{"formatVersion":2,$fields,"archive":[]}""").archive!!.size)
    }
}
