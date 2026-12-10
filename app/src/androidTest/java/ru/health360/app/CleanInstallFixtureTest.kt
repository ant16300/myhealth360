package ru.health360.app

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
class CleanInstallFixtureTest {
    @Test fun createSyntheticDiaryAndArchive() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = HealthDatabase.get(ctx).dao()
        assertTrue("Fresh diary must be empty", dao.exportMeasurements().isEmpty())
        assertTrue("Fresh archive must be empty", dao.exportDocuments().isEmpty())
        dao.addMeasurement(Measurement(type = "Пульс", value1 = 72.0, unit = "уд/мин", note = "Synthetic clean install fixture"))
        val dir = File(ctx.filesDir, "restored_archive").apply { mkdirs() }
        val file = File(dir, UUID.randomUUID().toString() + ".png")
        try {
            file.writeBytes(java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/r9sAAAAASUVORK5CYII="))
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", file)
            DocumentStore.add(ctx, dao, uri, "health360-upgrade-fixture.png", "Synthetic clean install fixture")
            assertEquals(1, dao.exportMeasurements().size)
            assertEquals(1, dao.exportDocuments().size)
        } finally { file.delete() }
    }
}
