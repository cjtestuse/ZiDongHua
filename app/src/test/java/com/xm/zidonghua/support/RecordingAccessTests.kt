package com.xm.zidonghua.support

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.settings.domain.RecordingAccess
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RecordingAccessTests {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    @Before fun setup() { app.getSharedPreferences("recording_access", Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() = setup()

    @Test fun `new installs are hidden and activation survives rebuilding the store`() = runBlocking {
        val access = RecordingAccess(app)
        assertFalse(access.enabled.value)
        assertFalse(RecordingAccess.isEnabled(app))
        assertTrue(access.enable())
        assertTrue(access.enabled.value)
        assertTrue(RecordingAccess.isEnabled(app))
        val reopened = RecordingAccess(app)
        assertTrue(reopened.enabled.value)
        assertTrue(reopened.enable())
        assertEquals(mapOf("enabled" to true), app.getSharedPreferences("recording_access", Context.MODE_PRIVATE).all)
    }
}
