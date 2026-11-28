/*
 * Copyright (C) 2025 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.localservice

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.core.processing.domain.model.DetectionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class LocalServiceStopTests {
    private val overlays = mockk<OverlayManager>(relaxed = true) {
        every { isStackHidden } returns MutableStateFlow(false)
    }
    private val smart = mockk<SmartProcessingRepository>(relaxed = true) {
        every { detectionState } returns MutableStateFlow(DetectionState.INACTIVE)
        every { stopScreenRecord() } returns null
    }
    private val workaroundEnabled = MutableStateFlow(false)
    private val dismissShade = mockk<() -> Boolean> { every { this@mockk.invoke() } returns false }
    private val onStop = mockk<() -> Unit>(relaxed = true)
    private val scenario = Scenario(Identifier(databaseId = 1), "Stop test", detectionQuality = 600)

    @Before
    fun grantOwnReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val permission = "${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        assertTrue(application.packageManager.getPackageInfo(application.packageName,
            PackageManager.GET_PERMISSIONS).requestedPermissions?.contains(permission) == true)
        // Android grants the app's own signature permission at installation; Robolectric needs this explicitly.
        Shadows.shadowOf(application).grantPermissions(permission)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `immediate stop followed by release still cleans up without delayed startup`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val service = service()
        service.startSmartScenario(0, null, scenario)
        service.stopScenario()
        service.release()
        advanceUntilIdle()
        assertFalse(service.isStarted)
        verify(exactly = 0) { smart.prepareWithoutScreenRecord() }
        verify(exactly = 0) { overlays.navigateTo(any(), any()) }
        verify(exactly = 1) { overlays.closeAll(any()) }
        verify(exactly = 1) { smart.stopScreenRecord() }
        verify(exactly = 1) { onStop() }
    }

    @Test
    fun `release alone initiates cleanup and repeated release is harmless`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val service = service()
        service.startSmartScenario(0, null, scenario)
        service.release()
        service.release()
        service.stopScenario()
        advanceUntilIdle()
        verify(exactly = 1) { onStop() }
        verify(exactly = 1) { smart.stopScreenRecord() }
    }

    @Test
    fun `unbind does not cancel cleanup and onStop waits for projection release`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val projectionRelease = CompletableDeferred<Unit>()
        every { smart.stopScreenRecord() } returns projectionRelease
        val service = service()
        service.startSmartScenario(0, null, scenario)
        service.stopScenario()
        service.release()
        runCurrent()
        verify(exactly = 1) { smart.stopScreenRecord() }
        verify(exactly = 0) { onStop() }
        service.startSmartScenario(0, null, scenario)
        projectionRelease.complete(Unit)
        advanceUntilIdle()
        verify(exactly = 1) { onStop() }
        verify(exactly = 0) { smart.prepareWithoutScreenRecord() }
        assertFalse(service.isStarted)
    }

    @Test
    fun `new scenario is blocked during cleanup but allowed after normal stop`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val projectionRelease = CompletableDeferred<Unit>()
        every { smart.stopScreenRecord() } returns projectionRelease
        val service = service()
        service.startSmartScenario(0, null, scenario)
        service.stopScenario()
        service.startSmartScenario(0, null, scenario)
        assertFalse(service.isStarted)
        runCurrent()
        projectionRelease.complete(Unit)
        advanceUntilIdle()
        service.startSmartScenario(0, null, scenario)
        assertTrue(service.isStarted)
        service.release()
        advanceUntilIdle()
        verify(exactly = 2) { onStop() }
    }

    @Test
    fun `explicit replacement waits for projection cleanup before allowing another scenario`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val projectionRelease = CompletableDeferred<Unit>()
        every { smart.stopScreenRecord() } returns projectionRelease
        val local = service()
        local.startSmartScenario(0, null, scenario)
        val replacement = async { local.stopScenarioAndAwait() }
        runCurrent()
        assertFalse(replacement.isCompleted)
        assertFalse(local.isStarted)
        verify(exactly = 0) { onStop() }
        projectionRelease.complete(Unit)
        runCurrent()
        replacement.await()
        verify(exactly = 1) { onStop() }
        local.startSmartScenario(0, null, scenario)
        assertTrue(local.isStarted)
        local.release()
        advanceUntilIdle()
    }

    @Test
    fun `replacement also waits for cleanup already initiated by manual stop`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val projectionRelease = CompletableDeferred<Unit>()
        every { smart.stopScreenRecord() } returns projectionRelease
        val local = service()
        local.startSmartScenario(0, null, scenario)
        local.stopScenario()
        val replacement = async { local.stopScenarioAndAwait() }
        runCurrent()
        assertFalse(replacement.isCompleted)
        projectionRelease.complete(Unit)
        advanceUntilIdle()
        replacement.await()
        verify(exactly = 1) { onStop() }
        local.release()
    }

    @Test
    fun `idle service replacement does not run cleanup unnecessarily`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val local = service()
        local.stopScenarioAndAwait()
        verify(exactly = 0) { onStop() }
        verify(exactly = 0) { smart.stopScreenRecord() }
        local.startSmartScenario(0, null, scenario)
        assertTrue(local.isStarted)
        local.release()
        advanceUntilIdle()
    }

    @Test
    fun `smart scenario stopped immediately never starts screen capture`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val service = service()
        service.startSmartScenario(0, Intent(), Scenario(Identifier(databaseId = 1), "Smart stop test", detectionQuality = 600))
        service.stopScenario()
        service.release()
        advanceUntilIdle()
        verify(exactly = 0) { smart.startScreenRecord(any(), any()) }
        verify(exactly = 1) { smart.stopScreenRecord() }
        verify(exactly = 1) { onStop() }
    }

    @Test
    fun `stop cancels pending detection requested from notification`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val pendingDetection = CompletableDeferred<Unit>()
        var cancelled = false
        coEvery { smart.startDetection(any()) } coAnswers {
            try { pendingDetection.await() } finally { cancelled = !pendingDetection.isCompleted }
        }
        val service = service()
        service.startSmartScenario(0, Intent(), Scenario(Identifier(databaseId = 1), "Smart stop test", detectionQuality = 600))
        runCurrent()
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.sendBroadcast(Intent("com.xm.zidonghua.PLAY").setPackage(context.packageName))
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        runCurrent()
        coVerify(exactly = 1) { smart.startDetection(any()) }
        service.stopScenario()
        service.release()
        advanceUntilIdle()
        assertTrue(cancelled)
        verify(exactly = 1) { onStop() }
    }

    @Test fun `input workaround changes reach all engines while service is alive`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val local = service()
        runCurrent()
        workaroundEnabled.value = true
        runCurrent()
        verify(exactly = 1) { smart.setInputBlockWorkaroundEnabled(true) }
        workaroundEnabled.value = false
        runCurrent()
        verify(exactly = 2) { smart.setInputBlockWorkaroundEnabled(false) }
        local.release()
        runCurrent()
        workaroundEnabled.value = true
        runCurrent()
        verify(exactly = 1) { smart.setInputBlockWorkaroundEnabled(true) }
    }

    private fun notificationAction(action: String) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.sendBroadcast(Intent("com.xm.zidonghua.$action").setPackage(context.packageName))
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test fun `notification play waits for shade dismissal before first action`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { dismissShade() } returns true
        val local = service()
        local.startSmartScenario(0, null, scenario)
        runCurrent()
        notificationAction("PLAY")
        runCurrent()
        verify(exactly = 1) { dismissShade() }
        coVerify(exactly = 0) { smart.startDetection(any()) }
        testScheduler.advanceTimeBy(999)
        runCurrent()
        coVerify(exactly = 0) { smart.startDetection(any()) }
        testScheduler.advanceTimeBy(1)
        runCurrent()
        coVerify(exactly = 1) { smart.startDetection(any()) }
        local.release()
        advanceUntilIdle()
    }

    @Test fun `pause during notification dismissal cancels pending play`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { dismissShade() } returns true
        val local = service()
        local.startSmartScenario(0, null, scenario)
        runCurrent()
        notificationAction("PLAY")
        runCurrent()
        notificationAction("PAUSE")
        runCurrent()
        advanceUntilIdle()
        coVerify(exactly = 0) { smart.startDetection(any()) }
        local.release()
        advanceUntilIdle()
    }

    @Test fun `stop cancels pending notification play and duplicate requests share one dismissal`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { dismissShade() } returns true
        val local = service()
        local.startSmartScenario(0, null, scenario)
        runCurrent()
        notificationAction("PLAY")
        runCurrent()
        notificationAction("PLAY")
        runCurrent()
        verify(exactly = 1) { dismissShade() }
        local.stopScenario()
        local.release()
        advanceUntilIdle()
        coVerify(exactly = 0) { smart.startDetection(any()) }
        verify(exactly = 1) { onStop() }
    }

    private fun service() = LocalService(
        context = ApplicationProvider.getApplicationContext<Context>(), overlayManager = overlays,
        appComponentsProvider = mockk<AppComponentsProvider>(relaxed = true) {
            every { scenarioActivityComponentName } returns ComponentName(
                ApplicationProvider.getApplicationContext<Context>().packageName, "ScenarioActivity")
        }, settingsRepository = mockk(relaxed = true) {
            every { isInputBlockWorkaroundEnabledFlow } returns workaroundEnabled
        },
        smartProcessingRepository = smart,

        dismissNotificationShade = dismissShade,
        onStart = { _, _ -> }, onStop = onStop,
    )
}
