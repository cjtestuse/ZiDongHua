package com.xm.zidonghua.scenarios

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.core.common.permissions.model.accessibilitySettingsIntent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.settings.domain.RecordingAccess
import com.xm.zidonghua.legal.ConsentStore
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.xm.zidonghua.scenarios.viewmodel.ScenarioViewModel
import dagger.hilt.android.internal.managers.ActivityComponentManager
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class ScenarioConfigurationRecoveryTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val model = mockk<ScenarioViewModel>(relaxed = true)
    private val scenario = mockk<Scenario>(relaxed = true)
    private val item = mockk<ScenarioListUiState.Item.ScenarioItem> { every { scenarioId } returns 42L }

    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        ConsentStore(app).acceptCurrentVersion()
        app.getSharedPreferences("recording_access", 0).edit().clear().commit()
        com.xm.zidonghua.recovery.StartupReadiness.ready.value = true
        every { model.startPermissionFlowIfNeeded(any(), any(), any()) } answers { secondArg<() -> Unit>().invoke() }
        every { model.accessibilitySettingsIntent() } returns accessibilitySettingsIntent(
            ComponentName(app.packageName, "com.xm.zidonghua.ZiDongHuaService"))
        coEvery { model.getSmartScenario(42) } returns scenario
        coEvery { model.requiresScreenCapture(42) } returns false
        coEvery { model.loadSmartScenario(any(), any(), any(), scenario, true) } returns true
    }

    @After fun cleanup() { Dispatchers.resetMain() }

    @Test fun `disconnected service provides recovery instead of a toast or successful launch`() {
        coEvery { model.awaitAccessibilityServiceReady() } returns false
        val host = activity().setup().visible()
        host.get().configureScenario(item)
        assertTrue(recoveryDialog().isShowing)
        assertFalse(host.get().isFinishing)
        assertFalse(RecordingAccess.isEnabled(app))
        coVerify(exactly = 0) { model.getSmartScenario(any()) }
        coVerify(exactly = 0) { model.loadSmartScenario(any(), any(), any(), any(), any()) }
        host.pause().stop().destroy()
    }

    @Test fun `return from system settings retries the same scenario without enabling recording`() {
        coEvery { model.awaitAccessibilityServiceReady() } returnsMany listOf(false, true, true)
        val host = activity().setup().visible()
        val page = host.get()
        page.configureScenario(item)
        recoveryDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val started = shadowOf(page).nextStartedActivityForResult
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, started.intent.action)
        assertEquals(0, started.intent.flags)
        page.activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_CANCELED, null)
        shadowOf(Looper.getMainLooper()).idle()
        coVerify(exactly = 1) { model.loadSmartScenario(page, Activity.RESULT_CANCELED, null, scenario, true) }
        assertTrue(page.isFinishing)
        assertFalse(RecordingAccess.isEnabled(app))
        host.pause().stop().destroy()
    }

    @Test fun `return without restoring the connection offers recovery again without starting a scene`() {
        coEvery { model.awaitAccessibilityServiceReady() } returns false
        val host = activity().setup().visible()
        val page = host.get()
        page.configureScenario(item)
        val first = recoveryDialog()
        first.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val started = shadowOf(page).nextStartedActivityForResult
        page.activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_CANCELED, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertNotSame(first, recoveryDialog())
        assertTrue(recoveryDialog().isShowing)
        coVerify(exactly = 0) { model.loadSmartScenario(any(), any(), any(), any(), any()) }
        host.pause().stop().destroy()
    }

    @Test fun `recording enabled also opens configuration directly when the service is connected`() {
        app.getSharedPreferences("recording_access", 0).edit().putBoolean("enabled", true).commit()
        coEvery { model.awaitAccessibilityServiceReady() } returns true
        val host = activity().setup().visible()
        host.get().configureScenario(item)
        assertTrue(host.get().isFinishing)
        assertTrue(RecordingAccess.isEnabled(app))
        coVerify(exactly = 1) { model.loadSmartScenario(any(), any(), any(), scenario, true) }
        host.pause().stop().destroy()
    }

    @Test fun `retry succeeds when a delayed service connects and cancel leaves the list usable`() {
        coEvery { model.awaitAccessibilityServiceReady() } returnsMany listOf(false, false, true, true)
        val host = activity().setup().visible()
        val page = host.get()
        page.configureScenario(item)
        recoveryDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        page.configureScenario(item)
        recoveryDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(page.isFinishing)
        coVerify(exactly = 1) { model.loadSmartScenario(any(), any(), any(), scenario, true) }
        host.pause().stop().destroy()
    }

    @Test fun `recreation retains selected scenario and recovery dialog`() {
        coEvery { model.awaitAccessibilityServiceReady() } returns false
        val host = activity().setup().visible()
        host.get().configureScenario(item)
        val state = Bundle()
        host.pause().stop().saveInstanceState(state).destroy()
        val next = activity().create(state).start().resume().visible()
        assertTrue(recoveryDialog().isShowing)
        coEvery { model.awaitAccessibilityServiceReady() } returns true
        recoveryDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        coVerify(exactly = 1) { model.getSmartScenario(42) }
        assertTrue(next.get().isFinishing)
        next.pause().stop().destroy()
    }

    @Test fun `repeated card taps cannot open duplicate permission or configuration flows`() {
        val connection = CompletableDeferred<Boolean>()
        coEvery { model.awaitAccessibilityServiceReady() } coAnswers { connection.await() }
        val host = activity().setup().visible()
        repeat(5) { host.get().configureScenario(item) }
        verify(exactly = 1) { model.startPermissionFlowIfNeeded(any(), any(), any()) }
        connection.complete(true)
        shadowOf(Looper.getMainLooper()).idle()
        coVerify(exactly = 1) { model.loadSmartScenario(any(), any(), any(), scenario, true) }
        host.pause().stop().destroy()
    }

    private fun recoveryDialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun activity() = Robolectric.buildActivity(ScenarioActivity::class.java).also {
        val activity = it.get()
        activity.setTheme(R.style.AppTheme)
        val hilt = requireNotNull(ScenarioActivity::class.java.superclass)
        hilt.getDeclaredField("injected").apply { isAccessible = true }.set(activity, true)
        hilt.getDeclaredField("componentManager").apply { isAccessible = true }
            .set(activity, mockk<ActivityComponentManager>(relaxed = true))
        ScenarioActivity::class.java.getDeclaredField("scenarioViewModel\$delegate")
            .apply { isAccessible = true }.set(activity, lazy { model })
        activity.supportFragmentManager.fragmentFactory = object : FragmentFactory() {
            override fun instantiate(classLoader: ClassLoader, className: String) = Fragment()
        }
    }
}
