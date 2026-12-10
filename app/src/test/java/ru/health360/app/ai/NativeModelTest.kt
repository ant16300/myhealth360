package ru.health360.app.ai
import org.junit.Assert.*
import org.junit.Test
class NativeModelTest {
    @Test fun onlyExactLabelsAllowed() {
        assertEquals(DiaryTopic.PRESSURE, NativeModel.parseLabel("1\n"))
        assertEquals(DiaryTopic.PULSE, NativeModel.parseLabel("2"))
        assertEquals(DiaryTopic.WEIGHT, NativeModel.parseLabel("3"))
        assertEquals(DiaryTopic.SLEEP, NativeModel.parseLabel("4"))
        assertEquals(DiaryTopic.WAIST, NativeModel.parseLabel("5"))
        assertEquals(DiaryTopic.MEDICINES, NativeModel.parseLabel("6"))
        assertEquals(DiaryTopic.ALL, NativeModel.parseLabel("7"))
        assertNull(NativeModel.parseLabel("0"))
        assertNull(NativeModel.parseLabel("1: take a pill"))
        assertNull(NativeModel.parseLabel("3\n2"))
        assertNull(NativeModel.parseLabel("8"))
    }
}
