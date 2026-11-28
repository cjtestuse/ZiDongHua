package com.xm.zidonghua.core.common.permissions.model

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class PermissionAccessibilityServiceTests {
    private val component = ComponentName("test.zidonghua", "test.zidonghua.AccessibilityService")
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var connected = false
    private val permission = PermissionAccessibilityService(component, { connected })

    @Before fun resetPermissionState() {
        setSystemState(false, null)
        shadowOf(context.getSystemService(AccessibilityManager::class.java))
            .setEnabledAccessibilityServiceList(emptyList())
    }

    @Test fun connectedServiceIsGranted() {
        connected = true
        assertTrue(permission.checkIfGranted(context))
    }

    @Test fun enabledFullComponentIsGrantedBeforeBinding() {
        setSystemState(true, component.flattenToString())
        assertTrue(permission.checkIfGranted(context))
    }

    @Test fun enabledShortComponentIsGrantedBeforeBinding() {
        setSystemState(true, component.flattenToShortString())
        assertTrue(permission.checkIfGranted(context))
    }

    @Test fun otherEnabledServicesDoNotGrantOurPermission() {
        setSystemState(true, "other.app/other.app.AccessibilityService")
        assertFalse(permission.checkIfGranted(context))
    }

    @Test fun componentPrefixDoesNotGrantOurPermission() {
        setSystemState(true, component.flattenToString() + "Other")
        assertFalse(permission.checkIfGranted(context))
    }

    @Test fun disabledAccessibilityDoesNotGrantListedComponent() {
        setSystemState(false, component.flattenToString())
        assertFalse(permission.checkIfGranted(context))
    }

    @Test fun malformedAndOtherComponentsAreSkipped() {
        setSystemState(true, "malformed:other.app/.Service:" + component.flattenToShortString())
        assertTrue(permission.checkIfGranted(context))
    }

    @Test fun enabledManagerComponentIsGrantedBeforeBinding() {
        val info = mockk<AccessibilityServiceInfo> { every { id } returns component.flattenToString() }
        shadowOf(context.getSystemService(AccessibilityManager::class.java))
            .setEnabledAccessibilityServiceList(listOf(info))
        assertTrue(permission.checkIfGranted(context))
    }

    @Test fun otherManagerComponentDoesNotGrantOurPermission() {
        val info = mockk<AccessibilityServiceInfo> { every { id } returns "other.app/.Service" }
        shadowOf(context.getSystemService(AccessibilityManager::class.java))
            .setEnabledAccessibilityServiceList(listOf(info))
        assertFalse(permission.checkIfGranted(context))
    }

    @Test fun absentSettingsDoNotGrantPermission() {
        assertFalse(permission.checkIfGranted(context))
    }

    @Test fun systemSettingsRemainUsableWhenManagerThrows() {
        setSystemState(true, component.flattenToString())
        val faultyContext = mockk<Context> {
            every { getSystemService(AccessibilityManager::class.java) } throws SecurityException("Unavailable")
            every { contentResolver } returns context.contentResolver
        }
        assertTrue(permission.checkIfGranted(faultyContext))
    }

    @Test fun unavailableSystemApisDoNotGrantPermission() {
        val faultyContext = mockk<Context> {
            every { getSystemService(AccessibilityManager::class.java) } throws SecurityException("Unavailable")
            every { contentResolver } throws SecurityException("Unavailable")
        }
        assertFalse(permission.checkIfGranted(faultyContext))
    }

    @Test fun recoverySettingsIntentTargetsOurServiceAndAllowsResultDelivery() {
        val intent = accessibilitySettingsIntent(component)
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, intent.action)
        assertEquals(0, intent.flags)
        assertEquals(component.flattenToString(), intent.getStringExtra(":settings:fragment_args_key"))
        assertEquals(component.flattenToString(), intent.getBundleExtra(":settings:show_fragment_args")
            ?.getString(":settings:fragment_args_key"))
    }

    private fun setSystemState(enabled: Boolean, services: String?) {
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, if (enabled) 1 else 0)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services)
    }
}
