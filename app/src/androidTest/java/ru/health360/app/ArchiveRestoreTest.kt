package ru.health360.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking
import ru.health360.app.data.*
import com.google.gson.Gson
import android.net.Uri

@RunWith(AndroidJUnit4::class)
class ArchiveRestoreTest {
    @Test fun encryptedBackupRestoresAttachmentAndDiary() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = HealthDatabase.get(ctx).dao()
        val previous = dao.snapshotBackup()
        val original = dao.exportDocuments().single { it.title == "health360-upgrade-fixture.png" }
        val bytes = checkNotNull(ctx.contentResolver.openInputStream(Uri.parse(original.uri))).use { it.readBytes() }
        val archive = ArchiveBackup.capture(ctx, listOf(original))
        val full = previous.copy(formatVersion = 2, archive = archive)
        val encrypted = BackupCodec.encrypt(Gson().toJson(full), "emulator-test-only")
        val restored = BackupCodec.parse(BackupCodec.decrypt(encrypted, "emulator-test-only"))
        ArchiveBackup.restore(ctx, dao, restored)
        val newDoc = dao.exportDocuments().single()
        assertEquals(original.title, newDoc.title)
        assertEquals(original.note, newDoc.note)
        assertNotEquals(original.uri, newDoc.uri)
        assertArrayEquals(bytes, checkNotNull(ctx.contentResolver.openInputStream(Uri.parse(newDoc.uri))).use { it.readBytes() })
        assertEquals(previous.measurements, dao.exportMeasurements())
        ArchiveBackup.restore(ctx, dao, previous)
        assertEquals(newDoc, dao.exportDocuments().single())
    }
}
