package ru.health360.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.ai.OcrOfflineTest
import ru.health360.app.updates.UpdateChecker

@RunWith(AndroidJUnit4::class)
class ConnectedPrivacyTest {
    @Test fun localOperationsDoNotTransmitWhenUpdatesDisabled() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ctx = instrumentation.targetContext
        val network = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = network.activeNetwork
        assertNotNull("Connected test requires an active network", active)
        assertTrue("Connected test requires internet capability",
            network.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
        val uid = Process.myUid()
        assertEquals(ctx.applicationInfo.uid, uid)
        fun bytes(): Pair<Long, Long> {
            val tx = TrafficStats.getUidTxBytes(uid)
            val rx = TrafficStats.getUidRxBytes(uid)
            assertTrue("UID traffic counters unavailable", tx >= 0 && rx >= 0)
            return tx to rx
        }
        val preferences = ctx.getSharedPreferences("release_check", Context.MODE_PRIVATE)
        assertTrue(preferences.edit().putBoolean("enabled", false).commit())
        val before = bytes()
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val device = UiDevice.getInstance(instrumentation)
        assertTrue("Diary screen did not open",
            device.wait(Until.hasObject(By.text("Ещё")), 30_000))
        OcrOfflineTest().bundledLanguagesInitializeWithoutDownloads()
        DoctorReportDeviceTest().longRussianNoteWrapsAcrossPages()
        DocumentStoreTest().independentCopySurvivesSourceDeletion()
        StreamArchiveTest().restoreLargerArchiveAndRejectTamperedFileBeforeChangingDiary()
        SystemClock.sleep(5_000)
        val after = bytes()
        println("Local operations UID traffic: TX=" + (after.first-before.first) + " RX=" + (after.second-before.second))
        assertEquals("Unexpected local-operation traffic", before, after)

        // Positive control: the real, fixed public release endpoint. No diary data is supplied.
        val tag = runBlocking { UpdateChecker.latest() }
        assertTrue("Expected a stable tag", Regex("^v?[0-9]+\\.[0-9]+\\.[0-9]+$").matches(tag))
        SystemClock.sleep(5_000)
        val control = bytes()
        println("Update request UID traffic: TX=" + (control.first-after.first) + " RX=" + (control.second-after.second))
        assertTrue("Positive control did not register transmitted and received bytes",
            control.first > after.first && control.second > after.second)
    }
}
