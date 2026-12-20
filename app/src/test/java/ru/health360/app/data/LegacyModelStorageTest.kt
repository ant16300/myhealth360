package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LegacyModelStorageTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun noModelDoesNotCreateOrRemoveOtherFiles() {
        val root = folder.newFolder()
        val diary = File(root, "diary.db").apply { writeText("synthetic diary") }
        assertNull(LegacyModelStorage.size(root))
        assertTrue(LegacyModelStorage.remove(root))
        assertEquals("synthetic diary", diary.readText())
    }

    @Test fun onlyExactInternalModelIsRemoved() {
        val root = folder.newFolder()
        val model = File(root, "local-qwen-15b-q4.gguf").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val unrelated = File(root, "other-model.gguf").apply { writeBytes(byteArrayOf(4)) }
        assertEquals(3L, LegacyModelStorage.size(root))
        assertTrue(LegacyModelStorage.remove(root))
        assertFalse(model.exists())
        assertTrue(unrelated.exists())
        assertNull(LegacyModelStorage.size(root))
    }
}
