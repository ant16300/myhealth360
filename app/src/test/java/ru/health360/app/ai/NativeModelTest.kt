package ru.health360.app.ai
import org.junit.Assert.*
import org.junit.Test
class NativeModelTest {
    @Test fun onlyExactLabelsAllowed() {
        assertEquals(DiaryTopic.PRESSURE, NativeModel.parseLabel("PRESSURE\n"))
        assertNull(NativeModel.parseLabel("PRESSURE: take a pill"))
        assertNull(NativeModel.parseLabel("UNKNOWN"))
        assertNull(NativeModel.parseLabel("WEIGHT\nPULSE"))
    }
}
