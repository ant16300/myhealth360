package ru.health360.app.ai

import org.junit.Assert.*
import org.junit.Test

class NativeModelStorageTest {
    @Test fun requiresSpaceForModelAndReserve() {
        assertFalse(NativeModel.enoughStorage(0))
        assertFalse(NativeModel.enoughStorage(1_349_999_999L))
        assertTrue(NativeModel.enoughStorage(1_350_000_000L))
        assertTrue(NativeModel.enoughStorage(2_000_000_000L))
    }
}
