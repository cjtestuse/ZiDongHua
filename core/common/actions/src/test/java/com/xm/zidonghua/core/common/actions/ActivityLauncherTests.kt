package com.xm.zidonghua.core.common.actions

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class ActivityLauncherTests {
    private val context = mockk<Context>(relaxed = true)
    private val launcher = mockk<LauncherApps>(relaxed = true)
    private val service = mockk<AccessibilityService>(relaxed = true)
    private val component = ComponentName("test.target", "test.target.IconAlias")
    private fun icon() = Intent.makeMainActivity(component)
    private val simple = ActivityLaunchRequest(advanced = false)

    @Test fun `ordinary application uses the system launcher API and keeps the selected alias`() {
        ActivityLauncher(context) { launcher }.start(icon(), simple, service)
        verify(exactly = 1) { launcher.startMainActivity(component, any(), null, null) }
        verify(exactly = 0) { service.startActivity(any()) }
    }

    @Test fun `advanced requests and extra parameters use the original intent without losing data`() {
        val custom = icon().putExtra("test.key", "test.value")
        val dispatcher = ActivityLauncher(context) { launcher }
        dispatcher.start(custom, simple, service)
        dispatcher.start(icon(), simple.copy(advanced = true), service)
        verify(exactly = 0) { launcher.startMainActivity(any(), any(), any(), any()) }
        verify(exactly = 1) { service.startActivity(match { it.getStringExtra("test.key") == "test.value" }) }
        verify(exactly = 2) { service.startActivity(any()) }
    }

    @Test fun `an unavailable launcher service retains the ordinary accessible route`() {
        ActivityLauncher(context) { null }.start(icon(), simple, service)
        verify(exactly = 1) { service.startActivity(any()) }
    }

    @Test fun `an explicit vendor launcher failure falls back once and does not retry a completed call`() {
        every { launcher.startMainActivity(any(), any(), any(), any()) } throws UnsupportedOperationException()
        ActivityLauncher(context) { launcher }.start(icon(), simple, service)
        verify(exactly = 1) { launcher.startMainActivity(any(), any(), any(), any()) }
        verify(exactly = 1) { service.startActivity(any()) }
    }

    @Test fun `a final regular launch rejection is preserved instead of being marked successful`() {
        every { launcher.startMainActivity(any(), any(), any(), any()) } throws SecurityException()
        every { service.startActivity(any()) } throws SecurityException()
        assertTrue(runCatching { ActivityLauncher(context) { launcher }.start(icon(), simple, service) }
            .exceptionOrNull() is SecurityException)
    }
}
