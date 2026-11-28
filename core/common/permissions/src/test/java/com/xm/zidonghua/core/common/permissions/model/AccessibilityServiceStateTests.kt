package com.xm.zidonghua.core.common.permissions.model

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.diagnostics.*
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class AccessibilityServiceStateTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val component = ComponentName("test.zidonghua", "test.zidonghua.Service")

    @Before fun setup() {
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, component.flattenToString())
        shadowOf(context.getSystemService(AccessibilityManager::class.java)).setEnabledAccessibilityServiceList(emptyList())
    }
    @After fun cleanup() { unmockkAll() }

    @Test fun `enabled but not connected is not a lost permission`() {
        val state = AccessibilityServiceState.read(context, component, false)
        assertTrue(state.isGranted)
        assertEquals(true, state.systemEnabled)
        assertEquals(true, state.listedInSettings)
        assertEquals(false, state.enabledByManager)
        assertFalse(state.connected)
    }

    @Test fun `system removing our component is distinguishable from another enabled service`() {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "other.app/.Service")
        val state = AccessibilityServiceState.read(context, component, false)
        assertFalse(state.isGranted)
        assertEquals(true, state.systemEnabled)
        assertEquals(false, state.listedInSettings)
    }

    @Test fun `unreadable system state stays unknown and actual connection still grants access`() {
        val unavailable = mockk<Context> {
            every { contentResolver } throws SecurityException("not exported")
            every { getSystemService(AccessibilityManager::class.java) } throws SecurityException("not exported")
        }
        val state = AccessibilityServiceState.read(unavailable, component, false)
        assertNull(state.systemEnabled)
        assertNull(state.listedInSettings)
        assertNull(state.enabledByManager)
        assertFalse(state.isGranted)
        assertTrue(AccessibilityServiceState.read(unavailable, component, true).isGranted)
    }

    @Test fun `diagnostics distinguish false readings from unavailable APIs using numeric masks only`() {
        mockkObject(DiagnosticLog)
        every { DiagnosticLog.record(any(), any(), any()) } just Runs
        AccessibilityServiceState(false, true, false, null).record(AccessibilityStatePhase.APP_RESUMED)
        verify(exactly = 1) { DiagnosticLog.record(DiagnosticEvent.ACCESSIBILITY_STATE,
            mapOf(DiagnosticMetric.PHASE to 1L, DiagnosticMetric.FLAGS to 2L, DiagnosticMetric.CONFIG_FLAGS to 7L), null) }
    }
}
