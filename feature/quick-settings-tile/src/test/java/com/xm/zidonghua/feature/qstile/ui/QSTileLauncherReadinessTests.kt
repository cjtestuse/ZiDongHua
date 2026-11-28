package com.xm.zidonghua.feature.qstile.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelStore
import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.common.permissions.PermissionsController
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.settings.domain.SettingsRepository
import com.xm.zidonghua.feature.qstile.domain.QSTileRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class QSTileLauncherReadinessTests {
    private val dispatcher = StandardTestDispatcher()
    private val component = ComponentName("test.zidonghua", "test.zidonghua.AccessibilityService")
    private val permissions = PermissionsController()
    private val store = ViewModelStore()
    private var connected = false
    private val tile = mockk<QSTileRepository>(relaxed = true) {
        every { isAccessibilityServiceStarted() } answers { connected }
    }
    private val smart = mockk<IRepository>(relaxed = true)
    private val settings = mockk<SettingsRepository>(relaxed = true)
    private val components = mockk<AppComponentsProvider> {
        every { automationServiceComponentName } returns component
    }
    private lateinit var activityController: ActivityController<AppCompatActivity>
    private lateinit var model: QSTileLauncherViewModel

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        activityController = Robolectric.buildActivity(AppCompatActivity::class.java)
        activityController.get().setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme)
        activityController.setup()
        ShadowSettings.setCanDrawOverlays(true)
        val resolver = activityController.get().contentResolver
        Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, component.flattenToShortString())
        model = QSTileLauncherViewModel(dispatcher, tile, permissions, smart, settings, components)
        store.put("launcher", model)
    }

    @After fun cleanup() {
        store.clear()
        activityController.pause().stop().destroy()
        Dispatchers.resetMain()
    }

    @Test fun enabledPermissionWaitsForBindingWithoutOpeningPermissionDialog() = runTest {
        var granted = 0
        var failed = 0
        model.startPermissionFlowIfNeeded(activityController.get(), { granted++ }, { fail("Permission was enabled") }, { failed++ })
        runCurrent()
        assertNull(permissions.currentRequestedPermission.value)
        assertEquals(0, granted)
        advanceTimeBy(700)
        connected = true
        runCurrent()
        assertEquals(1, granted)
        assertEquals(0, failed)
    }

    @Test fun connectedServiceContinuesImmediately() = runTest {
        connected = true
        var granted = 0
        model.startPermissionFlowIfNeeded(activityController.get(), { granted++ }, { fail() }, { fail() })
        runCurrent()
        assertEquals(1, granted)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun connectionTimeoutReportsFailureWithoutLaunching() = runTest {
        var failed = 0
        model.startPermissionFlowIfNeeded(activityController.get(), { fail("Unbound service accepted") }, { fail() }, { failed++ })
        advanceUntilIdle()
        assertEquals(1, failed)
        assertEquals(3_000L, testScheduler.currentTime)
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
    }

    @Test fun aNewPermissionRequestCancelsThePreviousWait() = runTest {
        var previous = 0
        var current = 0
        model.startPermissionFlowIfNeeded(activityController.get(), { previous++ }, { fail() }, { fail() })
        runCurrent()
        model.startPermissionFlowIfNeeded(activityController.get(), { current++ }, { fail() }, { fail() })
        connected = true
        runCurrent()
        assertEquals(0, previous)
        assertEquals(1, current)
    }

    @Test fun clearingLauncherCancelsPendingPermissionCallbacks() = runTest {
        model.startPermissionFlowIfNeeded(activityController.get(), { fail() }, { fail() }, { fail() })
        runCurrent()
        store.clear()
        connected = true
        advanceUntilIdle()
    }

    @Test fun screenlessLaunchWaitsThenReturnsAfterDispatch() = runTest {
        val scenario = mockk<Scenario>()
        coEvery { smart.getScenario(7) } returns scenario
        val launch = async { model.startSmartScenario(0, null, 7) }
        runCurrent()
        coVerify(exactly = 0) { smart.getScenario(any()) }
        connected = true
        advanceTimeBy(100)
        runCurrent()
        assertTrue(launch.await())
        verify(exactly = 1) { tile.startSmartScenario(0, null, scenario) }
    }

    @Test fun smartLaunchWaitsThenReturnsAfterDispatch() = runTest {
        val scenario = mockk<Scenario>()
        val projection = Intent()
        coEvery { smart.getScenario(9) } returns scenario
        val launch = async { model.startSmartScenario(1, projection, 9) }
        runCurrent()
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
        connected = true
        advanceTimeBy(100)
        runCurrent()
        assertTrue(launch.await())
        verify(exactly = 1) { tile.startSmartScenario(1, projection, scenario) }
    }

    @Test fun disconnectDuringScreenlessDatabaseReadPreventsDispatch() = runTest {
        connected = true
        coEvery { smart.getScenario(7) } answers { connected = false; mockk<Scenario>() }
        assertFalse(model.startSmartScenario(0, null, 7))
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
    }

    @Test fun disconnectDuringSmartDatabaseReadPreventsDispatch() = runTest {
        connected = true
        coEvery { smart.getScenario(9) } answers { connected = false; mockk<Scenario>() }
        assertFalse(model.startSmartScenario(1, Intent(), 9))
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
    }

    @Test fun screenlessConnectionTimeoutDoesNotReadOrDispatch() = runTest {
        assertFalse(model.startSmartScenario(0, null, 7))
        coVerify(exactly = 0) { smart.getScenario(any()) }
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
    }

    @Test fun smartConnectionTimeoutDoesNotReadOrDispatch() = runTest {
        assertFalse(model.startSmartScenario(1, Intent(), 9))
        coVerify(exactly = 0) { smart.getScenario(any()) }
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
    }

    @Test fun cancelledLaunchNeverDispatchesAfterLaterConnection() = runTest {
        val launch = async { model.startSmartScenario(0, null, 7) }
        runCurrent()
        launch.cancel()
        connected = true
        advanceUntilIdle()
        assertTrue(launch.isCancelled)
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
    }

    @Test fun missingTargetSceneDoesNotClaimStartupSucceeded() = runTest {
        connected = true
        coEvery { smart.getScenario(7) } returns null
        coEvery { smart.getScenario(9) } returns null
        assertFalse(model.startSmartScenario(0, null, 7))
        assertFalse(model.startSmartScenario(1, Intent(), 9))
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
        verify(exactly = 0) { tile.startSmartScenario(any(), any(), any()) }
    }
    @Test fun directLaunchDispatchesWithoutProjectionToken() = runTest {
        connected = true
        val scenario = mockk<Scenario>()
        coEvery { smart.getScenario(9) } returns scenario
        coEvery { smart.getRules(9) } returns emptyList()
        val requirement = async { model.requiresScreenCapture(9) }
        advanceUntilIdle()
        assertFalse(requirement.await())
        assertTrue(model.startSmartScenario(0, null, 9))
        verify(exactly=1) { tile.startSmartScenario(0, null, scenario) }
    }

}
