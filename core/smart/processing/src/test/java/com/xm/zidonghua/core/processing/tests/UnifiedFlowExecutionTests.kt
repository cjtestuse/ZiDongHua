package com.xm.zidonghua.core.processing.tests

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.core.processing.data.processor.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class UnifiedFlowExecutionTests {
    private fun id(value: Long) = Identifier(databaseId = value)
    private val owner = id(1)
    private val scene = id(2)
    private val androidExecutor = mockk<AndroidActionExecutor>(relaxed = true)
    private fun increment(value: Double = 1.0) = ChangeCounter(id(3), owner, "Increment", 0, "n", ChangeCounter.OperationType.ADD, CounterOperationValue.Number(value))
    private fun reached(n: Double) = ConditionSet(listOf(TriggerCondition.OnCounterCountReached(id(4), owner, "Counter", "n", ComparisonOperation.GREATER_OR_EQUALS, CounterOperationValue.Number(n))))
    private fun rule(actions: List<Action>) = RuleEvent(owner, scene, "Rule", AND, actions)
    private fun processor(rule: RuleEvent, clock: () -> Long = System::currentTimeMillis) = ScenarioProcessor(null,
        mockk(relaxed = true), false,listOf(rule), listOf(Counter("n", 0.0, scene)),
        { _, _, _ -> null }, androidExecutor, onStopRequested = {}, progressListener = null, clock = clock)
        .also { it.onScenarioStart(ApplicationProvider.getApplicationContext()) }

    @Test fun `fixed group repetition is consecutive and consumes only one trigger`() = runTest {
        val p = processor(rule(listOf(increment())).copy(repeatCount = 2,
            actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.COUNT, 3)))
        try {
            p.process(); assertEquals(3.0, p.processingState.getCounterValue("n")!!, 0.0)
            assertTrue(p.processingState.isEventEnabled(1))
            p.process(); assertEquals(6.0, p.processingState.getCounterValue("n")!!, 0.0)
            assertFalse(p.processingState.isEventEnabled(1))
        } finally { p.onScenarioEnd() }
    }

    @Test fun `negative configured values execute consistently in counter actions waits and branches`() = runTest {
        val equalsNegative = ConditionSet(listOf(TriggerCondition.OnCounterCountReached(id(40), owner,
            "Negative target", "n", ComparisonOperation.EQUALS, CounterOperationValue.Number(-12.5))))
        val actions = listOf(
            increment(-12.5).copy(operation = ChangeCounter.OperationType.SET),
            WaitCondition(id(41), owner, "Wait for negative value", conditionSet = equalsNegative),
            ConditionalActionGroup(id(42), owner, "Check negative value", conditionSet = equalsNegative,
                thenActions = listOf(increment(-2.5).copy(id = id(43))),
                elseActions = listOf(increment(1000.0).copy(id = id(44)))),
            increment(-5.0).copy(id = id(45), operation = ChangeCounter.OperationType.MINUS),
        )
        assertTrue(actions.all { it.isComplete() })
        val p = processor(rule(actions))
        try {
            p.process()
            assertEquals(-10.0, p.processingState.getCounterValue("n")!!, 0.0)
            assertFalse(p.processingState.isEventEnabled(1))
        } finally { p.onScenarioEnd() }
    }

    @Test fun `until checks before entering and after each entire group`() = runTest {
        for (goal in listOf(0.0, 3.0)) {
            val p = processor(rule(listOf(increment())).copy(actionGroupRepetition = ActionGroupRepetition(
                ActionGroupRepeatMode.UNTIL, endConditions = reached(goal))))
            try { p.process(); assertEquals(goal, p.processingState.getCounterValue("n")!!, 0.0) }
            finally { p.onScenarioEnd() }
        }
    }

    @Test fun `one evaluation selects true or otherwise branch without rechecking after side effects`() = runTest {
        val group = ConditionalActionGroup(id(5), owner, "Branch", conditionSet = reached(1.0),
            thenActions = listOf(increment(10.0).copy(id=id(31))), elseActions = listOf(increment(1.0).copy(id=id(32)), increment(2.0).copy(id=id(33))))
        val p = processor(rule(listOf(group)).copy(repeatCount = 2))
        try {
            p.process(); assertEquals(3.0, p.processingState.getCounterValue("n")!!, 0.0)
            p.process(); assertEquals(13.0, p.processingState.getCounterValue("n")!!, 0.0)
        } finally { p.onScenarioEnd() }
    }

    @Test fun `relative wait starts when entered instead of at scene startup`() = runTest {
        val timer = TriggerCondition.OnTimerReached(id(6), owner, "Wait", 200, false)
        val wait = WaitCondition(id(7), owner, "Wait", conditionSet = ConditionSet(listOf(timer)), checkIntervalMs = 50)
        val p = processor(rule(listOf(Pause(id(8), owner, "Before", 0, 500), wait, increment())), { testScheduler.currentTime })
        try {
            val job = launch { p.process() }
            advanceTimeBy(650); runCurrent()
            assertEquals(0.0, p.processingState.getCounterValue("n")!!, 0.0)
            advanceUntilIdle(); job.join()
            assertEquals(1.0, p.processingState.getCounterValue("n")!!, 0.0)
            assertTrue(testScheduler.currentTime >= 700)
        } finally { p.onScenarioEnd() }
    }

    @Test fun `wait timeout stops later actions and does not consume trigger`() = runTest {
        val wait = WaitCondition(id(7), owner, "Wait", conditionSet = reached(1.0), timeoutMs = 200, checkIntervalMs = 50)
        val p = processor(rule(listOf(wait, increment())))
        try {
            val failure = runCatching { p.process() }.exceptionOrNull()
            assertTrue(failure is AutomationExecutionException)
            assertEquals(0.0, p.processingState.getCounterValue("n")!!, 0.0)
            assertTrue(p.processingState.isEventEnabled(1))
        } finally { p.onScenarioEnd() }
    }

    @Test fun `continue timeout is explicit and already fulfilled wait does not delay`() = runTest {
        val wait = WaitCondition(id(7), owner, "Wait", conditionSet = reached(1.0), timeoutMs = 200,
            checkIntervalMs = 50, onTimeout = WaitTimeoutBehavior.CONTINUE)
        val p = processor(rule(listOf(wait, increment(), wait.copy(id = id(8)), increment())))
        try {
            p.process()
            assertEquals(200, testScheduler.currentTime)
            assertEquals(2.0, p.processingState.getCounterValue("n")!!, 0.0)
        } finally { p.onScenarioEnd() }
    }

    @Test fun `cancel during a wait or until prevents later actions`() = runTest {
        for (until in listOf(false, true)) {
            val wait = WaitCondition(id(7), owner, "Wait", conditionSet = reached(1.0))
            val r = rule(listOf(wait, increment())).let { if (until) it.copy(actionGroupRepetition = ActionGroupRepetition(
                ActionGroupRepeatMode.UNTIL, endConditions = reached(2.0))) else it }
            val p = processor(r)
            try {
                val job = launch { p.process() }; runCurrent(); job.cancelAndJoin()
                assertEquals(0.0, p.processingState.getCounterValue("n")!!, 0.0)
                assertTrue(p.processingState.isEventEnabled(1))
            } finally { p.onScenarioEnd() }
        }
    }

    @Test fun `single-check branch timer reads rule time instead of resetting at the decision`() = runTest {
        val set = ConditionSet(listOf(TriggerCondition.OnTimerReached(id(20),owner,"Branch timer",200,false)))
        val group = ConditionalActionGroup(id(21),owner,"Branch",conditionSet=set,
            thenActions=listOf(increment().copy(id=id(22))),elseActions=listOf(increment(10.0).copy(id=id(23))))
        val p = processor(rule(listOf(Pause(id(24),owner,"Before",0,300),group)), { testScheduler.currentTime })
        try { p.process(); assertEquals(1.0,p.processingState.getCounterValue("n")!!,0.0) }
        finally { p.onScenarioEnd() }
    }

    @Test fun `branch timer check matches debugging and resets only when the rule is reenabled`() = runTest {
        val set = ConditionSet(listOf(TriggerCondition.OnTimerReached(id(20),owner,"Branch timer",200,false)))
        val group = ConditionalActionGroup(id(21),owner,"Branch",conditionSet=set,thenActions=listOf(increment()))
        val r=rule(listOf(group))
        val p=processor(r, { testScheduler.currentTime })
        try {
            assertFalse(p.evaluateDebugFlowConditions(r,set,false).first)
            advanceTimeBy(201)
            assertTrue(p.evaluateDebugFlowConditions(r,set,false).first)
            p.processingState.disableEvent(1);p.processingState.enableEvent(1)
            assertFalse(p.evaluateDebugFlowConditions(r,set,false).first)
            advanceTimeBy(201)
            assertTrue(p.evaluateDebugFlowConditions(r,set,false).first)
        } finally { p.onScenarioEnd() }
    }

    private fun touch(i: Long) = Touch(id(i), owner, "Touch", gesture = TouchGesture(listOf(
        TouchStroke(0, listOf(TouchPoint(0, 10f, 20f), TouchPoint(300, 10f, 20f))))))

    @Test fun `shell touch actions and explicit pauses share a clock while editing remains unchanged`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { androidExecutor.canBatchTouchActions() } returns true
        coEvery { androidExecutor.dispatchTouchGesture(any()) } returns true
        val source = listOf(touch(10), Pause(id(11), owner, "Pause", 1, 75), touch(12))
        val p = processor(rule(source))
        try {
            p.process()
            coVerify(exactly = 1) { androidExecutor.dispatchTouchGesture(match { it.durationMs == 675L && it.strokes.size == 2 }) }
            coVerify(exactly = 1) { androidExecutor.beginTouchPlaybackSession() }
            coVerify(exactly = 1) { androidExecutor.endTouchPlaybackSession() }
            assertEquals(3, source.size)
        } finally { p.onScenarioEnd(); Dispatchers.resetMain() }
    }

    @Test fun `recorded touch rejects a different display before any injection`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val calibrated = touch(10).copy(referenceWidth = 100, referenceHeight = 200)
        val executor = ActionExecutor(androidExecutor, mockk(relaxed = true), false,
            displaySize = { android.graphics.Point(200, 100) })
        try {
            val failure = runCatching { executor.executeActions(rule(listOf(calibrated))) }.exceptionOrNull()
            assertTrue(failure is AutomationExecutionException)
            assertEquals(com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.DISPLAY_CHANGED,
                (failure as AutomationExecutionException).diagnosticReason)
            coVerify(exactly = 0) { androidExecutor.beginTouchPlaybackSession() }
            coVerify(exactly = 0) { androidExecutor.dispatchTouchGesture(any()) }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `cancel injection always ends touch session and keeps trigger available`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        coEvery { androidExecutor.dispatchTouchGesture(any()) } coAnswers { awaitCancellation() }
        val p = processor(rule(listOf(touch(10), increment())))
        try {
            val job = launch { p.process() }; runCurrent(); job.cancelAndJoin()
            coVerify(exactly = 1) { androidExecutor.endTouchPlaybackSession() }
            assertEquals(0.0, p.processingState.getCounterValue("n")!!, 0.0)
            assertTrue(p.processingState.isEventEnabled(1))
        } finally { p.onScenarioEnd(); Dispatchers.resetMain() }
    }

    @Test fun `shell recorded operations in consecutive ordinary rules retain one touch clock`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { androidExecutor.canBatchTouchActions() } returns true
        coEvery { androidExecutor.dispatchTouchGesture(any()) } returns true
        val first = rule(listOf(touch(10)))
        val secondId = id(20)
        val second = RuleEvent(secondId, scene, "Second", AND,
            listOf(Pause(id(21), secondId, "Gap", 0, 40), touch(22).copy(eventId = secondId)), priority = 1)
        val p = ScenarioProcessor(null, mockk(relaxed = true), false,listOf(first, second), emptyList(),
            { _, _, _ -> null }, androidExecutor, onStopRequested = {}, progressListener = null)
        p.onScenarioStart(ApplicationProvider.getApplicationContext())
        try {
            p.process()
            coVerify(exactly = 1) { androidExecutor.dispatchTouchGesture(match { it.durationMs == 640L }) }
            assertFalse(p.processingState.isEventEnabled(1))
            assertFalse(p.processingState.isEventEnabled(20))
        } finally { p.onScenarioEnd(); Dispatchers.resetMain() }
    }

    @Test fun `cooldown starts after all repetitions and uses draft identifiers independently`() = runTest {
        val draftId = Identifier(tempId = 123)
        val r = rule(listOf(increment(), Pause(id(30), owner, "Pause", 1, 100)))
            .copy(id = draftId, isRepeatInfinite = true, cooldownMs = 300,
                actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.COUNT, 3))
        val p = processor(r) { testScheduler.currentTime }
        try {
            p.process()
            assertEquals(300, testScheduler.currentTime)
            assertTrue(p.processingState.isCooldownRunning(r))
            advanceTimeBy(299)
            assertTrue(p.processingState.isCooldownRunning(r))
            advanceTimeBy(1)
            assertFalse(p.processingState.isCooldownRunning(r))
        } finally { p.onScenarioEnd() }
    }

    @Test fun `image wait borrows frames and releases bitmap lock on completion or cancellation`() = runTest {
        val frame = android.graphics.Bitmap.createBitmap(100, 200, android.graphics.Bitmap.Config.ARGB_8888)
        val reference = android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
        val image = ScreenCondition.Image(id(60), owner, "Image", 80, true, 10, "local.png",
            android.graphics.Rect(0, 0, 10, 10), com.xm.zidonghua.core.domain.model.WHOLE_SCREEN)
        val detector = mockk<com.xm.zidonghua.core.detection.ImageDetector>(relaxed = true) {
            every { detectImage(any(), any(), any(), any(), any()) } returns com.xm.zidonghua.core.detection.DetectionResult(true)
        }
        val scaling = mockk<com.xm.zidonghua.core.processing.data.scaling.ScalingManager>(relaxed = true) {
            every { getScreenConditionScalingInfo(image) } returns com.xm.zidonghua.core.processing.data.scaling.ScreenConditionScalingInfo.Image(image, image.area, image.area)
        }
        for (cancel in listOf(false, true)) {
            clearMocks(detector, answers = false)
            val wait = WaitCondition(id(7), owner, "Wait", conditionSet = ConditionSet(listOf(image)))
            val p = ScenarioProcessor(detector, scaling, false,listOf(rule(listOf(wait, increment()))),
                listOf(Counter("n", 0.0, scene)), { _, _, _ -> if (cancel) awaitCancellation() else reference }, androidExecutor,
                onStopRequested = {}, progressListener = null, frames = { frame })
            p.onScenarioStart(ApplicationProvider.getApplicationContext())
            try {
                val job = launch { p.process() }; runCurrent()
                if (cancel) job.cancelAndJoin() else job.join()
                verify(exactly = 1) { detector.setScreenBitmap(frame) }
                verify(exactly = 1) { detector.releaseScreenBitmap(frame) }
                assertFalse(frame.isRecycled)
                assertEquals(if (cancel) 0.0 else 1.0, p.processingState.getCounterValue("n")!!, 0.0)
            } finally { p.onScenarioEnd() }
        }
        clearMocks(detector, answers = false)
        every { detector.setScreenBitmap(frame) } throws IllegalStateException("lock failure fixture")
        val p = processor(rule(listOf(increment())))
        val session = FlowConditionSession(ConditionSet(listOf(image)), rule(listOf(increment())), p.processingState,
            detector, scaling, { _, _, _ -> reference }, { frame }, { testScheduler.currentTime })
        try {
            try { session.evaluate(); fail("Frame setup failure ignored") }
            catch (_: IllegalStateException) { }
            verify(exactly = 0) { detector.releaseScreenBitmap(any()) }
        } finally { session.close(); p.onScenarioEnd() }
        frame.recycle(); reference.recycle()
    }
}
