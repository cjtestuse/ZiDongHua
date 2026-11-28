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
package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Point
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.display.recorder.DisplayRecorder
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.data.DetectorEngine
import com.xm.zidonghua.core.processing.data.DetectorState
import com.xm.zidonghua.core.processing.data.scaling.ScalingManager
import com.xm.zidonghua.core.processing.data.processor.SceneActionExecutor
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.AND
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class DetectorEngineStopTests {
    private val displayConfigManager = mockk<DisplayConfigManager>(relaxed = true)
    private val recorder = mockk<DisplayRecorder>(relaxed = true)
    private val scaling = mockk<ScalingManager>(relaxed = true)
    private val detector = mockk<ImageDetector>(relaxed = true)
    private val sceneExecutor = mockk<SceneActionExecutor>(relaxed = true)
    private val androidExecutor = mockk<com.xm.zidonghua.core.common.actions.AndroidActionExecutor>(relaxed = true)
    private var orientationListener: ((Context) -> Unit)? = null
    private val context = mockk<Context>(relaxed = true)
    private val intent = mockk<Intent>(relaxed = true)
    private val size = Point(1080, 1920)

    private val captureFailure = kotlinx.coroutines.flow.MutableStateFlow<com.xm.zidonghua.core.display.recorder.ScreenCaptureException?>(null)

    @Before
    fun setUp() {
        every { displayConfigManager.displayConfig } returns DisplayConfig(
            sizePx = size, orientation = Configuration.ORIENTATION_PORTRAIT,
            safeInsetTopPx = 0, roundedCorners = emptyMap(),
        )
        every { displayConfigManager.addOrientationListener(any()) } answers { orientationListener = firstArg() }
        every { scaling.startScaling(any(), any()) } returns size
        every { scaling.refreshScaling() } returns size
        coEvery { recorder.validateScreenCapture() } returns true
        coEvery { recorder.acquireLatestFrame() } returns null
        every { recorder.captureFailure } returns captureFailure
    }

    @Test
    fun `stop before recording startup completes releases projection`() = runTest {
        coEvery { recorder.validateScreenCapture() } coAnswers { CompletableDeferred<Boolean>().await() }
        val engine = engine()
        engine.startScreenRecord(0, intent, null)
        runCurrent()
        assertEquals(DetectorState.TRANSITIONING, engine.state.value)
        val stopped = engine.stopScreenRecord()
        advanceUntilIdle()
        assertTrue(checkNotNull(stopped).isCompleted)
        assertEquals(DetectorState.CREATED, engine.state.value)
        coVerify(exactly = 1) { recorder.stopProjection() }
        verify(exactly = 1) { displayConfigManager.removeOrientationListener(any()) }
    }

    @Test fun `rotation during capture validation rechecks the new surface instead of retaining an old failure`() = runTest {
        var config = displayConfigManager.displayConfig
        every { displayConfigManager.displayConfig } answers { config }
        var attempts = 0
        coEvery { recorder.validateScreenCapture() } coAnswers {
            attempts++
            if (attempts == 1) {
                config = config.copy(sizePx=Point(1920,1080),orientation=Configuration.ORIENTATION_LANDSCAPE)
                orientationListener?.invoke(context)
                false
            } else true
        }
        val engine = engine();engine.startScreenRecord(0,intent,null);runCurrent()
        assertEquals(DetectorState.RECORDING,engine.state.value)
        assertEquals(2,attempts)
        coVerify(exactly=1) { recorder.resizeDisplay(Point(1920,1080)) }
        engine.stopScreenRecord();advanceUntilIdle()
    }

    @Test fun `permission startup reads current dimensions and an unchanged capture failure is reported once`() = runTest {
        var config = displayConfigManager.displayConfig
        every { displayConfigManager.displayConfig } answers { config }
        coEvery { recorder.startProjection(any(),any(),any()) } coAnswers {
            config = config.copy(sizePx=Point(1920,1080),orientation=Configuration.ORIENTATION_LANDSCAPE)
        }
        coEvery { recorder.validateScreenCapture() } returns false
        val engine = engine();engine.startScreenRecord(0,intent,null);runCurrent()
        coVerify(exactly=1) { recorder.startScreenRecord(Point(1920,1080)) }
        coVerify(exactly=1) { recorder.validateScreenCapture() }
        assertEquals(DetectorState.ERROR_SCREEN_IMAGE_CAPTURE_FAILED,engine.state.value)
        engine.stopScreenRecord();advanceUntilIdle()
    }

    @Test
    fun `immediate stop prevents late recording after cleanup`() = runTest {
        val engine = engine()
        engine.startScreenRecord(0, intent, null)
        engine.stopScreenRecord()
        advanceUntilIdle()
        assertEquals(DetectorState.CREATED, engine.state.value)
        coVerify(exactly = 1) { recorder.stopProjection() }
        coVerify(exactly = 0) { recorder.startProjection(any(), any(), any()) }
        coVerify(exactly = 0) { recorder.startScreenRecord(any()) }
        engine.startScreenRecord(0, intent, null)
        runCurrent()
        assertEquals(DetectorState.RECORDING, engine.state.value)
        engine.stopScreenRecord()
        advanceUntilIdle()
        coVerify(exactly = 2) { recorder.stopProjection() }
    }

    @Test
    fun `stop during detection initialization closes native detector`() = runTest {
        val engine = startRecording()
        coEvery { recorder.resizeDisplay(any()) } coAnswers { CompletableDeferred<Unit>().await() }
        startDetection(engine)
        runCurrent()
        assertEquals(DetectorState.STARTING, engine.state.value)
        engine.stopScreenRecord()
        advanceUntilIdle()
        verify(exactly = 1) { detector.close() }
        coVerify(exactly = 1) { recorder.stopProjection() }
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun `full stop during pause releases recording`() = runTest {
        val engine = startRecording()
        startDetection(engine)
        runCurrent()
        engine.stopDetection()
        assertEquals(DetectorState.TRANSITIONING, engine.state.value)
        engine.stopScreenRecord()
        advanceUntilIdle()
        verify(exactly = 1) { detector.close() }
        coVerify(exactly = 1) { recorder.stopProjection() }
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun `full stop cancels a pending pause resize`() = runTest {
        val engine = startRecording()
        startDetection(engine)
        runCurrent()
        coEvery { recorder.resizeDisplay(any()) } coAnswers { CompletableDeferred<Unit>().await() }
        engine.stopDetection()
        runCurrent()
        val stopped = engine.stopScreenRecord()
        advanceUntilIdle()
        assertTrue(checkNotNull(stopped).isCompleted)
        verify(exactly = 1) { detector.close() }
        coVerify(exactly = 1) { recorder.stopProjection() }
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun `cleanup survives a cancelled recording scope`() = runTest {
        coEvery { recorder.validateScreenCapture() } coAnswers {
            checkNotNull(currentCoroutineContext()[Job]?.parent).cancel()
            awaitCancellation()
        }
        val engine = engine()
        engine.startScreenRecord(0, intent, null)
        runCurrent()
        val stopped = engine.stopScreenRecord()
        advanceUntilIdle()
        assertTrue(checkNotNull(stopped).isCompleted)
        coVerify(exactly = 1) { recorder.stopProjection() }
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun `duplicate stops share cleanup and await actual projection release`() = runTest {
        val release = CompletableDeferred<Unit>()
        coEvery { recorder.stopProjection() } coAnswers { release.await() }
        val engine = startRecording()
        val first = engine.stopScreenRecord()
        assertSame(first, engine.stopScreenRecord())
        runCurrent()
        assertFalse(checkNotNull(first).isCompleted)
        assertEquals(DetectorState.TRANSITIONING, engine.state.value)
        engine.startScreenRecord(0, intent, null)
        engine.startDetection(context, scenario(),listOf(com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule), emptyList(), false) { detector }
        release.complete(Unit)
        advanceUntilIdle()
        assertTrue(first.isCompleted)
        coVerify(exactly = 1) { recorder.stopProjection() }
        coVerify(exactly = 1) { recorder.startProjection(any(), any(), any()) }
        verify(exactly = 0) { detector.init() }
        assertNull(engine.stopScreenRecord())
    }

    @Test
    fun `pending orientation resize is cancelled by full stop`() = runTest {
        val engine = startRecording()
        checkNotNull(orientationListener)(context)
        engine.stopScreenRecord()
        advanceUntilIdle()
        verify(exactly = 0) { scaling.refreshScaling() }
        coVerify(exactly = 0) { recorder.resizeDisplay(any()) }
        coVerify(exactly = 1) { recorder.stopProjection() }
    }

    @Test
    fun `capture error does not block cleanup`() = runTest {
        coEvery { recorder.validateScreenCapture() } returns false
        val engine = engine()
        engine.startScreenRecord(0, intent, null)
        runCurrent()
        assertEquals(DetectorState.ERROR_SCREEN_IMAGE_CAPTURE_FAILED, engine.state.value)
        engine.stopScreenRecord()
        advanceUntilIdle()
        coVerify(exactly = 1) { recorder.stopProjection() }
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun `native load error does not block recording cleanup`() = runTest {
        val engine = startRecording()
        engine.startDetection(context, scenario(),listOf(com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule), emptyList(), false) { null }
        runCurrent()
        assertEquals(DetectorState.ERROR_NATIVE_DETECTOR_LIB_NOT_FOUND, engine.state.value)
        engine.stopScreenRecord()
        advanceUntilIdle()
        coVerify(exactly = 1) { recorder.stopProjection() }
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun `macro failure closes processing without joining itself and preserves recording until acknowledged`() = runTest {
        val engine = startRecording()
        coEvery { recorder.acquireLatestFrame() } coAnswers { Thread.sleep(5); com.xm.zidonghua.core.display.recorder.CapturedFrame(mockk<Bitmap>(relaxed=true),System.nanoTime()) }
        coEvery { sceneExecutor.execute(any()) } throws com.xm.zidonghua.core.processing.data.processor.AutomationExecutionException(com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.INVALID_CONFIGURATION,"Synthetic invalid scene")
        engine.startDetection(context,scenario(),listOf(macroEvent()),emptyList(), false) { detector }
        runCurrent()
        assertEquals(DetectorState.RECORDING,engine.state.value)
        assertEquals(com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.INVALID_CONFIGURATION,engine.executionError.value)
        verify(exactly=1) { scaling.startScaling(scenario().detectionQuality.toDouble(),listOf(macroEvent())) }
        verify(exactly=1) { detector.close() }
        coVerify(exactly=0) { recorder.stopProjection() }
        engine.stopScreenRecord();advanceUntilIdle()
        assertEquals(DetectorState.CREATED,engine.state.value)
        assertNull(engine.executionError.value)
        coVerify(exactly=1) { recorder.stopProjection() }
    }

    @Test
    fun `full stop waits for macro cleanup before stopping shared projection`() = runTest {
        val gate=CompletableDeferred<Unit>()
        val engine=startRecording()
        coEvery { recorder.acquireLatestFrame() } coAnswers { Thread.sleep(5); com.xm.zidonghua.core.display.recorder.CapturedFrame(mockk<Bitmap>(relaxed=true),System.nanoTime()) }
        coEvery { sceneExecutor.execute(any()) } coAnswers {
            try { awaitCancellation() } finally { withContext(NonCancellable) { gate.await() } }
        }
        engine.startDetection(context,scenario(),listOf(macroEvent()),emptyList(), false) { detector }
        runCurrent();val stop=engine.stopScreenRecord();runCurrent()
        assertFalse(checkNotNull(stop).isCompleted)
        coVerify(exactly=0) { recorder.stopProjection() }
        gate.complete(Unit);advanceUntilIdle()
        assertTrue(stop.isCompleted)
        coVerify(exactly=1) { recorder.stopProjection() }
        assertEquals(DetectorState.CREATED,engine.state.value)
        assertNull(engine.executionError.value)
    }

    @Test fun `rule debug waits for confirmation and never schedules another enabled rule`() = runTest {
        val engine = startRecording()
        val target = com.xm.zidonghua.core.domain.model.event.RuleEvent(
            Identifier(databaseId = 10), scenario().id, "Debug", AND,
            listOf(com.xm.zidonghua.core.domain.model.action.Pause(
                Identifier(databaseId = 11), Identifier(databaseId = 10), "Wait", 0, 1)))
        val session = com.xm.zidonghua.core.processing.domain.RuleDebugSession(target)
        engine.startDetection(context, scenario(),listOf(target, macroEvent().let {
            com.xm.zidonghua.core.domain.model.event.RuleEvent(it.id, it.scenarioId, it.name, AND, it.actions)
        }), emptyList(), false, debugSession = session) { detector }
        runCurrent()
        advanceTimeBy(10_000); runCurrent()
        assertTrue(session.state.value.initialized)
        assertEquals(com.xm.zidonghua.core.processing.domain.RuleDebugPhase.CONDITIONS, session.state.value.phase)
        assertTrue(session.next()); advanceTimeBy(500); runCurrent()
        assertEquals(com.xm.zidonghua.core.processing.domain.RuleDebugPhase.ACTIONS, session.state.value.phase)
        assertTrue(session.next()); advanceTimeBy(500); runCurrent()
        assertEquals(com.xm.zidonghua.core.processing.domain.RuleDebugPhase.COMPLETED, session.state.value.phase)
        coVerify(exactly = 0) { sceneExecutor.execute(any()) }
        engine.stopScreenRecord(); advanceUntilIdle()
        assertEquals(DetectorState.CREATED, engine.state.value)
        assertEquals(1, session.state.value.history.size)
    }

    @Test fun `paused debug uses capture callbacks without a polling timer or unused native detector`() = runTest {
        val engine = startRecording()
        val target = com.xm.zidonghua.core.domain.model.event.RuleEvent(
            Identifier(databaseId = 10), scenario().id, "Paused", AND,
            listOf(com.xm.zidonghua.core.domain.model.action.Pause(
                Identifier(databaseId = 11), Identifier(databaseId = 10), "Wait", 0, 1)))
        val session = com.xm.zidonghua.core.processing.domain.RuleDebugSession(target)
        engine.startDetection(context, scenario(),listOf(target), emptyList(), false,
            debugSession = session) { error("No screen conditions: native detector must not be loaded") }
        runCurrent(); advanceTimeBy(500); runCurrent()
        assertTrue(session.state.value.initialized)
        assertTrue(session.state.value.history.isEmpty())
        coVerify(exactly = 0) { recorder.retainLatestFrame() }
        coVerify(exactly = 0) { recorder.acquireLatestFrame() }
        engine.stopDetection(); runCurrent()
        assertEquals(DetectorState.RECORDING, engine.state.value)
        io.mockk.clearMocks(recorder, answers = false)
        advanceTimeBy(500); runCurrent()
        // Returning to the parent menu retains projection; its producer must still be drained.
        coVerify(exactly = 0) { recorder.retainLatestFrame() }
        coVerify(exactly = 0) { recorder.stopProjection() }
        engine.stopScreenRecord(); advanceUntilIdle()
        // A stopped session leaves no timer running to read a released projection.
        io.mockk.clearMocks(recorder, answers = false)
        advanceTimeBy(5_000); runCurrent()
        coVerify(exactly = 0) { recorder.retainLatestFrame() }
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test fun `debug frame reader failure closes the projection instead of leaving a frozen session`() = runTest {
        val engine = startRecording()
        captureFailure.value = com.xm.zidonghua.core.display.recorder.ScreenCaptureException(IllegalStateException("Capture lost"))
        val target = com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule
        val session = com.xm.zidonghua.core.processing.domain.RuleDebugSession(target)
        engine.startDetection(context, scenario(),listOf(target), emptyList(), false,
            debugSession = session) { detector }
        advanceUntilIdle()
        assertEquals(DetectorState.CREATED, engine.state.value)
        assertEquals(com.xm.zidonghua.core.processing.domain.RuleDebugPhase.STOPPED, session.state.value.phase)
        coVerify(exactly = 1) { recorder.stopProjection() }
    }

    @Test fun `rule debug can be stopped during asynchronous initialization`() = runTest {
        val engine = startRecording()
        coEvery { recorder.resizeDisplay(any()) } coAnswers { CompletableDeferred<Unit>().await() }
        val target = com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule
        val session = com.xm.zidonghua.core.processing.domain.RuleDebugSession(target)
        engine.startDetection(context, scenario(),listOf(target), emptyList(), false,
            debugSession = session) { detector }
        runCurrent(); assertEquals(DetectorState.STARTING, engine.state.value)
        engine.stopScreenRecord(); advanceUntilIdle()
        assertEquals(DetectorState.CREATED, engine.state.value)
        assertEquals(com.xm.zidonghua.core.processing.domain.RuleDebugPhase.STOPPED, session.state.value.phase)
        verify(exactly = 1) { detector.close() }
    }

    private fun macroEvent():RuleEvent {
        val eventId=Identifier(databaseId=3)
        return RuleEvent(eventId,Identifier(databaseId=1),"Macro timer",AND,
            actions=listOf(RunScene(Identifier(databaseId=4),eventId,"Run",0,Identifier(databaseId=9),"Macro")),
            conditions=listOf(TriggerCondition.OnTimerReached(Identifier(databaseId=5),eventId,"Timer",1,false)), keepDetecting = true, isRepeatInfinite = true)
    }

    @Test fun `an ordinary launch rejection stops following actions without crashing and permits a fresh run`() = runTest {
        kotlinx.coroutines.Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val engine = engine()
        try {
            engine.prepareWithoutScreenRecord()
            coEvery { androidExecutor.startActivityWithDiagnostics(any(), any()) } coAnswers {
                com.xm.zidonghua.core.common.actions.ActivityLaunchResult(
                    secondArg<com.xm.zidonghua.core.common.actions.ActivityLaunchRequest>().trace,
                    com.xm.zidonghua.core.common.actions.ActivityLaunchStatus.REJECTED,
                    com.xm.zidonghua.core.common.actions.ActivityLaunchFailure.SECURITY_DENIED)
            }
            val eventId = Identifier(databaseId = 2)
            val launch = com.xm.zidonghua.core.domain.model.action.Intent(Identifier(databaseId = 3), eventId,
                "private.action", 0, false, false, Intent.ACTION_MAIN,
                android.content.ComponentName("private.target", "private.target.Entry"), 0)
            val next = com.xm.zidonghua.core.domain.model.action.SystemAction(Identifier(databaseId = 4), eventId,
                "private.next", 1, com.xm.zidonghua.core.domain.model.action.SystemAction.Type.HOME)
            val rule = com.xm.zidonghua.core.domain.model.event.RuleEvent(eventId, Identifier(databaseId = 1),
                "private.rule", AND, listOf(launch, next))
            repeat(2) {
                engine.startDetection(context, scenario(),listOf(rule), emptyList(), false) { error("No native detector required") }
                advanceUntilIdle()
                assertEquals(DetectorState.READY, engine.state.value)
            }
            coVerify(exactly = 2) { androidExecutor.startActivityWithDiagnostics(any(), any()) }
            verify(exactly = 0) { androidExecutor.performGlobalAction(any()) }
            verify(exactly = 0) { androidExecutor.performGlobalActionWithResult(any()) }
        } finally { engine.stopScreenRecord(); advanceUntilIdle(); kotlinx.coroutines.Dispatchers.resetMain() }
    }

    @Test fun `rotation interrupts a debug wait while retaining its cursor and projection`() = runTest {
        val engine = startRecording()
        val id = Identifier(databaseId = 10)
        val target = com.xm.zidonghua.core.domain.model.event.RuleEvent(id, scenario().id, "Debug rotation", AND,
            listOf(com.xm.zidonghua.core.domain.model.action.Pause(Identifier(databaseId = 11), id, "Long wait", 0, 60_000)))
        val session = com.xm.zidonghua.core.processing.domain.RuleDebugSession(target)
        engine.startDetection(context, scenario(),listOf(target), emptyList(), false,
            debugSession = session) { error("No detector required") }
        runCurrent(); session.next(); advanceTimeBy(300); runCurrent()
        assertEquals(com.xm.zidonghua.core.processing.domain.RuleDebugPhase.ACTIONS, session.state.value.phase)
        session.next(); advanceTimeBy(300); runCurrent()
        assertTrue(session.state.value.busy)
        io.mockk.clearMocks(recorder, answers = false)
        checkNotNull(orientationListener)(context)
        advanceTimeBy(1_000); runCurrent()
        assertFalse(session.state.value.busy)
        assertEquals(0, session.state.value.actionIndex)
        assertTrue(session.state.value.history.isEmpty())
        assertTrue(session.state.value.error!!.contains("方向"))
        coVerify(exactly = 1) { recorder.resizeDisplay(any()) }
        coVerify(exactly = 0) { recorder.stopProjection() }
        engine.stopScreenRecord(); advanceUntilIdle()
    }

    @Test fun `rotation bounds an active long rule without replaying its completed side effects`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val engine = startRecording()
        try {
            val id = Identifier(databaseId = 10)
            val imageRule = com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule
            val target = imageRule.copy(id = id, conditions = emptyList(), actions = listOf(
                com.xm.zidonghua.core.domain.model.action.SystemAction(Identifier(databaseId = 11), id, "Home", 0,
                    com.xm.zidonghua.core.domain.model.action.SystemAction.Type.HOME),
                com.xm.zidonghua.core.domain.model.action.Pause(Identifier(databaseId = 12), id, "Wait", 1, 60_000),
                com.xm.zidonghua.core.domain.model.action.WaitCondition(Identifier(databaseId = 13), id, "Image wait", 2,
                    com.xm.zidonghua.core.domain.model.condition.ConditionSet(imageRule.conditions))))
            val bitmap = android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
            coEvery { recorder.acquireLatestFrame() } returns com.xm.zidonghua.core.display.recorder.CapturedFrame(bitmap, 1)
            every { androidExecutor.performGlobalActionWithResult(any()) } returns true
            val pauseEntered = java.util.concurrent.atomic.AtomicBoolean(false)
            coEvery { androidExecutor.awaitSystemNavigation() } coAnswers { pauseEntered.set(true); Unit }
            engine.startDetection(context, scenario(),listOf(target), emptyList()) { detector }
            runCurrent()
            assertEquals(DetectorState.DETECTING, engine.state.value)
            // Home runs on real Dispatchers.IO. Do not advance virtual time until the
            // processor has actually entered its following long pause.
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
            while (!pauseEntered.get() && System.nanoTime() < deadline) { runCurrent(); Thread.sleep(2) }
            assertTrue("Processor did not enter the long pause", pauseEntered.get())
            runCurrent()
            checkNotNull(orientationListener)(context)
            advanceTimeBy(3_000); runCurrent()
            assertEquals(DetectorState.RECORDING, engine.state.value)
            assertEquals(com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.DISPLAY_CHANGED, engine.executionError.value)
            verify(exactly = 1) { androidExecutor.performGlobalActionWithResult(any()) }
        } finally { engine.stopScreenRecord(); advanceUntilIdle(); Dispatchers.resetMain() }
    }

    @Test fun `ordinary pause cancels startup before the native factory runs`() = runTest {
        val engine = startRecording()
        var factoryCalls = 0
        engine.startDetection(context, scenario(), listOf(com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule), emptyList()) {
            factoryCalls++; detector
        }
        assertEquals(DetectorState.STARTING, engine.state.value)
        assertEquals(0, factoryCalls)
        engine.stopDetection()
        advanceUntilIdle()
        assertEquals(0, factoryCalls)
        assertEquals(DetectorState.RECORDING, engine.state.value)
        verify(exactly = 0) { detector.init() }
        engine.stopScreenRecord(); advanceUntilIdle()
    }

    @Test fun `a blocking native factory does not block the caller or stop and its result is released`() = runTest {
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val caller = Thread.currentThread()
        var factoryThread: Thread? = null
        val engine = engine(worker)
        fun awaitState(state: DetectorState) {
            val deadline = System.nanoTime() + 5_000_000_000L
            while (engine.state.value != state && System.nanoTime() < deadline) Thread.sleep(5)
            assertEquals(state, engine.state.value)
        }
        try {
            engine.startScreenRecord(0, intent, null); awaitState(DetectorState.RECORDING)
            val beforeStart = System.nanoTime()
            engine.startDetection(context, scenario(), listOf(com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule), emptyList()) {
                factoryThread = Thread.currentThread(); entered.countDown()
                check(release.await(3, java.util.concurrent.TimeUnit.SECONDS)); detector
            }
            assertTrue("Native work blocked the caller", System.nanoTime() - beforeStart < 250_000_000L)
            assertTrue(entered.await(2, java.util.concurrent.TimeUnit.SECONDS))
            assertNotSame(caller, factoryThread)
            val beforeStop = System.nanoTime(); engine.stopDetection()
            assertTrue("Stop waited for native work on the caller", System.nanoTime() - beforeStop < 250_000_000L)
            release.countDown(); awaitState(DetectorState.RECORDING)
            verify(exactly = 1) { detector.close() }
            verify(exactly = 0) { detector.init() }
        } finally {
            release.countDown(); engine.stopScreenRecord()?.join(); worker.close()
        }
    }

    private fun TestScope.engine(dispatcher: kotlinx.coroutines.CoroutineDispatcher = StandardTestDispatcher(testScheduler)) = DetectorEngine(
        ioDispatcher = dispatcher,
        displayConfigManager = displayConfigManager, bitmapRepository = mockk(relaxed = true),
        scalingManager = scaling, displayRecorder = recorder, actionExecutor = androidExecutor,
        settingsRepository = mockk(relaxed = true),
        appComponentsProvider = mockk(relaxed = true) { every { originalAppId } returns "test.app" }, ocrModelsRepository = mockk(relaxed = true), sceneExecutor = sceneExecutor,
    )

    private fun TestScope.startRecording(): DetectorEngine = engine().also {
        it.startScreenRecord(0, intent, null)
        runCurrent()
        assertEquals(DetectorState.RECORDING, it.state.value)
    }

    private fun scenario() = Scenario(id = Identifier(databaseId = 1), name = "Stop test", detectionQuality = 600)

    private fun startDetection(engine: DetectorEngine) {
        engine.startDetection(context, scenario(),listOf(com.xm.zidonghua.core.processing.utils.ScreenCaptureTestData.rule), emptyList(), false) { detector }
    }
}
