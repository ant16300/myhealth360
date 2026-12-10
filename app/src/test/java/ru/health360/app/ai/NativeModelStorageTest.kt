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
    @Test fun respectsSystemMemoryPressure() {
        assertFalse(NativeModel.canStartInference(true, 2_000_000_000L, 500_000_000L))
        assertFalse(NativeModel.canStartInference(false, 500_000_000L, 500_000_000L))
        assertFalse(NativeModel.canStartInference(false, 499_999_999L, 500_000_000L))
        assertFalse(NativeModel.canStartInference(false, 0L, 0L))
        assertFalse(NativeModel.canStartInference(false, 1_000_000_000L, -1L))
        assertTrue(NativeModel.canStartInference(false, 2_000_000_000L, 500_000_000L))
    }
}
