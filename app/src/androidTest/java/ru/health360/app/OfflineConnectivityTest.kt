package ru.health360.app

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineConnectivityTest {
    @Test fun noActiveNetworkForApplication() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val connectivity = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        assertNull("Offline tests must run without an active app network", connectivity.activeNetwork)
    }
}
