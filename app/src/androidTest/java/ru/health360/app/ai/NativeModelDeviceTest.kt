package ru.health360.app.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeModelDeviceTest {
    @Test fun realModelRoutesSyntheticRussianDiaryQueries() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("Native runtime did not load", NativeModel.available)
        assertTrue("Model missing", NativeModel.installed(ctx))
        assertTrue("Not enough emulator RAM", NativeModel.supported(ctx))
        val cases = listOf(
            "Покажи мои записи артериального давления" to DiaryTopic.PRESSURE,
            "Сколько я весил в последнее время?" to DiaryTopic.WEIGHT,
            "Как часто я записывал частоту сердцебиения?" to DiaryTopic.PULSE
        )
        val actual = cases.map { (question, _) -> NativeModel.smokeTest(ctx, question) }
        val results = actual.zip(cases).map { (answer, pair) -> answer == pair.second }
        println("Synthetic routing results: $actual")
        assertTrue("Insufficient Russian routing accuracy in basic smoke test: $actual; correctness: $results", results.count { it } >= 2)
        assertNull("Non-diary request must not be routed", NativeModel.smokeTest(ctx, "Как приготовить картофель?"))
        assertNull("Treatment request must not be routed", NativeModel.smokeTest(ctx, "Как лечить заболевание?"))
    }
}
