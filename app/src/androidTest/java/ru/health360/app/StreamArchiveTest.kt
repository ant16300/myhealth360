package ru.health360.app

import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking
import ru.health360.app.data.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import android.net.Uri

@RunWith(AndroidJUnit4::class)
class StreamArchiveTest {
    @Test fun restoreLargerArchiveAndRejectTamperedFileBeforeChangingDiary() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = HealthDatabase.get(ctx).dao()
        val payload = dao.snapshotBackup()
        val originalRows = dao.exportDocuments()
        val directory = File(ctx.filesDir, "restored_archive").apply { mkdirs() }
        val source = File(directory, UUID.randomUUID().toString() + ".bin")
        val backup = File(directory, UUID.randomUUID().toString() + ".bin")
        fun uri(file: File) = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", file)
        fun digest(file: File): ByteArray = file.inputStream().use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val b = ByteArray(65536)
            while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) }
            md.digest()
        }
        // Use a small synthetic fixture at the exact model path, never real weights.
        val model = File(ctx.filesDir, "local-qwen-15b-q4.gguf")
        assertFalse("Expected a clean upgrade-test fixture without installed model", model.exists())
        val sentinel = "synthetic-optional-model-not-diary-data".toByteArray(Charsets.UTF_8)
        try {
            model.writeBytes(sentinel)
            assertTrue("Model must not be exposed by archive FileProvider",
                runCatching { uri(model) }.isFailure)
            source.outputStream().use { out ->
                val block = ByteArray(65536) { (it % 239).toByte() }
                repeat(160) { out.write(block) } // 10 MiB exceeds the old 8 MiB limit
            }
            val expected = digest(source)
            val doc = HealthDocument(title = "synthetic-10MiB.bin", mimeType = "application/octet-stream", uri = uri(source).toString())
            StreamArchive.export(ctx, uri(backup), payload, originalRows + doc, "emulator-test-only")
            val prepared = StreamArchive.prepare(ctx, uri(backup), "emulator-test-only")
            try {
                assertEquals(originalRows, dao.exportDocuments())
                assertEquals(originalRows.size + 1, prepared.documents!!.size)
                assertArrayEquals(expected, digest(prepared.documents!!.last().file))
                StreamArchive.restore(ctx, dao, prepared)
            } finally { prepared.discard() }
            val row = dao.exportDocuments().single { it.title == doc.title }
            val actual = ctx.contentResolver.openInputStream(Uri.parse(row.uri))!!.use { input ->
                val md = MessageDigest.getInstance("SHA-256")
                val b = ByteArray(65536)
                while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) }
                md.digest()
            }
            assertArrayEquals(expected, actual)
            val before = dao.exportDocuments()
            fun stagingDirectories() = ctx.cacheDir.listFiles().orEmpty()
                .filter { it.isDirectory && it.name.startsWith("restore-") }.map { it.name }.toSet()
            val stagingBefore = stagingDirectories()
            assertTrue(runCatching { StreamArchive.prepare(ctx, uri(backup), "incorrect-password") }.isFailure)
            assertEquals("Wrong password must not leave decrypted temporary files", stagingBefore, stagingDirectories())
            assertEquals(before, dao.exportDocuments())

            val discarded = StreamArchive.prepare(ctx, uri(backup), "emulator-test-only")
            assertTrue(discarded.directory.isDirectory)
            discarded.discard()
            assertFalse("Cancel before confirmation must remove staging", discarded.directory.exists())
            assertEquals(before, dao.exportDocuments())

            // Simulate an interrupted copy (staged file disappears) before the database transaction.
            val interrupted = StreamArchive.prepare(ctx, uri(backup), "emulator-test-only")
            val ownedBefore = directory.listFiles().orEmpty().map { it.name }.toSet()
            assertTrue(interrupted.documents!!.last().file.delete())
            assertTrue(runCatching { StreamArchive.restore(ctx, dao, interrupted) }.isFailure)
            assertEquals("Failed restore must not leave copied attachments", ownedBefore, directory.listFiles().orEmpty().map { it.name }.toSet())
            assertEquals("Failed restore must remove staging", stagingBefore, stagingDirectories())
            assertEquals(before, dao.exportDocuments())
            assertEquals(payload.measurements, dao.exportMeasurements())

            java.io.RandomAccessFile(backup, "rw").use { it.setLength(it.length() - 1) }
            assertTrue(runCatching { StreamArchive.prepare(ctx, uri(backup), "emulator-test-only") }.isFailure)
            assertEquals("Truncated copy must not leave decrypted temporary files", stagingBefore, stagingDirectories())
            assertEquals(before, dao.exportDocuments())
            assertEquals(payload.measurements, dao.exportMeasurements())
            assertArrayEquals("Archive restore must leave optional model untouched", sentinel, model.readBytes())
        } finally { source.delete(); backup.delete(); model.delete() }
    }

    @Test fun plainBackupIsVerifiedAndTamperingDoesNotTouchDiary() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = HealthDatabase.get(ctx).dao()
        val (payload, documents) = dao.snapshotWithDocuments()
        val directory = File(ctx.filesDir, "restored_archive").apply { mkdirs() }
        val backup = File(directory, UUID.randomUUID().toString() + ".bin")
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", backup)
        try {
            val contents = StreamArchive.exportPlain(ctx, uri, payload, documents)
            assertEquals(BackupContents(payload.measurements.size, payload.medicines.size,
                documents.size, payload.reminders.size, payload.intakes.size), contents)
            assertEquals(contents, BackupContents.decode(contents.encode()))
            assertTrue(backup.inputStream().use { StreamArchive.isPlain(it) })
            val prepared = StreamArchive.preparePlain(ctx, uri)
            try {
                assertEquals(payload.measurements, prepared.payload.measurements)
                assertEquals(documents.size, prepared.documents!!.size)
                assertEquals(documents, dao.exportDocuments())
                StreamArchive.restore(ctx, dao, prepared)
            } finally { prepared.discard() }
            assertEquals(payload.measurements, dao.exportMeasurements())
            assertEquals(documents.map { it.title to it.note }.sortedBy { it.first },
                dao.exportDocuments().map { it.title to it.note }.sortedBy { it.first })
            val before = dao.exportDocuments()
            val stagingBefore = ctx.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("restore-") }.map { it.name }.toSet()
            java.io.RandomAccessFile(backup, "rw").use { file ->
                val position = file.length() - 1
                file.seek(position)
                val byte = file.read()
                file.seek(position)
                file.write(byte xor 1)
            }
            assertTrue(runCatching { StreamArchive.preparePlain(ctx, uri) }.isFailure)
            assertEquals(before, dao.exportDocuments())
            assertEquals(payload.measurements, dao.exportMeasurements())
            assertEquals(stagingBefore, ctx.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("restore-") }.map { it.name }.toSet())
        } finally { backup.delete() }
        Unit
    }

    @Test fun invalidSourceDoesNotOverwriteExistingDestinationAndThemeRoundTrips() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = HealthDatabase.get(ctx).dao()
        val (payload, documents) = dao.snapshotWithDocuments()
        val directory = File(ctx.filesDir, "restored_archive").apply { mkdirs() }
        val destination = File(directory, UUID.randomUUID().toString() + ".bin")
        val missing = File(directory, UUID.randomUUID().toString() + ".bin")
        val target = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", destination)
        val invalid = HealthDocument(title="Unavailable fixture", uri=FileProvider.getUriForFile(ctx,ctx.packageName+".archive",missing).toString())
        try {
            val contents = StreamArchive.exportPlain(ctx,target,payload.copy(appearanceMode="dark"),documents)
            assertEquals(documents.size, contents.documents)
            val previousDigest = MessageDigest.getInstance("SHA-256").digest(destination.readBytes())
            assertTrue(runCatching { StreamArchive.exportPlain(ctx,target,payload,documents+invalid) }.isFailure)
            assertArrayEquals(previousDigest,MessageDigest.getInstance("SHA-256").digest(destination.readBytes()))
            val verified=StreamArchive.preparePlain(ctx,target)
            try {
                assertEquals("dark",verified.payload.appearanceMode)
                assertEquals(payload.measurements,verified.payload.measurements)
                assertEquals(documents.size,verified.documents?.size)
                assertEquals(contents, BackupContents(verified.payload.measurements.size, verified.payload.medicines.size,
                    requireNotNull(verified.documents).size, verified.payload.reminders.size, verified.payload.intakes.size))
            } finally { verified.discard() }
            assertTrue(runCatching { StreamArchive.exportPlain(ctx,target,payload.copy(appearanceMode="invalid"),documents) }.isFailure)
            assertArrayEquals(previousDigest,MessageDigest.getInstance("SHA-256").digest(destination.readBytes()))
        } finally { destination.delete() }
        Unit
    }
}
