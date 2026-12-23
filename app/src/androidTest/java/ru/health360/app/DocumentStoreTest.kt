package ru.health360.app
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DocumentStoreTest {
    @Test fun independentCopySurvivesSourceDeletion() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = HealthDatabase.get(ctx).dao()
        // The archive provider must expose only explicitly granted attachment URIs.
        val authority = ctx.packageName + ".archive"
        val provider = requireNotNull(ctx.packageManager.resolveContentProvider(authority, 0))
        assertFalse("Archive provider must not be exported", provider.exported)
        assertTrue("Explicit URI grants must be supported", provider.grantUriPermissions)
        val outside = File(ctx.filesDir, "outside-archive-" + UUID.randomUUID())
        try {
            outside.writeText("Synthetic private file")
            assertTrue("Files outside the archive must not receive shareable URIs",
                runCatching { FileProvider.getUriForFile(ctx, authority, outside) }.isFailure)
            assertTrue("Database must not receive a shareable URI",
                runCatching { FileProvider.getUriForFile(ctx, authority, ctx.getDatabasePath("health360-encrypted.db")) }.isFailure)
        } finally { outside.delete() }
        val dir = File(ctx.filesDir, "restored_archive").apply { mkdirs() }
        val original = File(dir, UUID.randomUUID().toString() + ".png")
        val expected = byteArrayOf(1,2,3,4,5)
        original.writeBytes(expected)
        val source = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", original)
        var row: HealthDocument? = null
        try {
            val id = DocumentStore.add(ctx, dao, source, "Synthetic photo", "Synthetic note")
            row = dao.exportDocuments().single { it.id == id }
            assertNotEquals(source.toString(), row.uri)
            assertEquals("Synthetic note", row.note)
            assertTrue(original.delete())
            assertArrayEquals(expected, ctx.contentResolver.openInputStream(Uri.parse(row.uri))!!.use { it.readBytes() })
            // A sparse file exercises the metadata guard without writing 100 MiB of data.
            val oversized = File(dir, UUID.randomUUID().toString() + ".png")
            try {
                java.io.RandomAccessFile(oversized, "rw").use { it.setLength(100L * 1024 * 1024 + 1) }
                val rowsBefore = dao.exportDocuments().map { it.id }.toSet()
                val filesBefore = dir.list()?.toSet().orEmpty()
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", oversized)
                val result = runCatching { DocumentStore.add(ctx, dao, uri, "Oversized synthetic document") }
                assertTrue("Oversized document must be rejected", result.isFailure)
                assertTrue(result.exceptionOrNull()?.message?.contains("100 МиБ") == true)
                assertEquals(rowsBefore, dao.exportDocuments().map { it.id }.toSet())
                assertEquals(filesBefore, dir.list()?.toSet().orEmpty())
            } finally { oversized.delete() }
            // A rejected import must neither create a database row nor leave a private copy.
            val empty = File(dir, UUID.randomUUID().toString() + ".png").apply { writeBytes(byteArrayOf()) }
            try {
                val rowsBefore = dao.exportDocuments().map { it.id }.toSet()
                val filesBefore = dir.list()?.toSet().orEmpty()
                val emptyUri = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", empty)
                val failure = runCatching { DocumentStore.add(ctx, dao, emptyUri, "Empty test document") }
                assertTrue("Empty documents must be rejected", failure.isFailure)
                assertEquals(rowsBefore, dao.exportDocuments().map { it.id }.toSet())
                assertEquals(filesBefore, dir.list()?.toSet().orEmpty())

                val invalidSource = runCatching { DocumentStore.add(ctx, dao, Uri.fromFile(empty), "Invalid source") }
                assertTrue("Non-content URIs must be rejected", invalidSource.isFailure)
                assertEquals(rowsBefore, dao.exportDocuments().map { it.id }.toSet())
                assertEquals(filesBefore, dir.list()?.toSet().orEmpty())
            } finally {
                empty.delete()
            }
        } finally {
            original.delete()
            row?.let { dao.deleteDocument(it.id); ArchiveBackup.deleteOwned(ctx, it.uri) }
        }
    }

    @Test fun manualLabCanBeSavedEditedAndBackedUpWithoutPhoto() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = HealthDatabase.get(ctx).dao()
        var id: Long? = null
        try {
            val created = DocumentStore.saveManualLab(ctx, dao, null, "Synthetic lab", "Дата: 01.01.2026\nПоказатель: 2,5 ед.")
            id = created
            val before = dao.exportDocuments().single { it.id == created }
            assertEquals(DocumentStore.manualLabMime, before.mimeType)
            assertTrue(before.note.contains("2,5"))
            assertTrue(ctx.contentResolver.openInputStream(Uri.parse(before.uri))!!.bufferedReader().use { it.readText() }.contains("2,5"))
            assertEquals(created, DocumentStore.saveManualLab(ctx, dao, before, "Synthetic lab edited", "Показатель: 3,1 ед."))
            val after = dao.exportDocuments().single { it.id == created }
            assertEquals(before.addedAt, after.addedAt)
            assertNotEquals(before.uri, after.uri)
            assertTrue(after.note.contains("3,1"))
            assertTrue(runCatching { ctx.contentResolver.openInputStream(Uri.parse(before.uri))?.close() }.isFailure)
            val backup = ArchiveBackup.capture(ctx, listOf(after)).single()
            assertEquals(DocumentStore.manualLabMime, backup.mimeType)
            assertEquals(after.note, backup.note)
            assertTrue(runCatching { DocumentStore.saveManualLab(ctx, dao, after, "", "invalid") }.isFailure)
            assertEquals(after, dao.exportDocuments().single { it.id == created })
        } finally {
            id?.let { key -> dao.exportDocuments().firstOrNull { it.id == key }?.let {
                dao.deleteDocument(it.id)
                ArchiveBackup.deleteOwned(ctx, it.uri)
            } }
        }
        Unit
    }
}
