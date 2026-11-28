package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.detection.DetectionResult
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.domain.model.*
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.data.scaling.*
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class RuleDebugProcessorTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private val eventId = id(10)
    private val color = ScreenCondition.Color(Identifier(-1, true), eventId, "Color", 80, true, 0, 0, Rect(0, 0, 1, 1))
    private val counter = TriggerCondition.OnCounterCountReached(id(2), eventId, "Counter", "count",
        ComparisonOperation.EQUALS, CounterOperationValue.Number(3.0))
    private val detector = mockk<ImageDetector>(relaxed = true)
    private val scaling = mockk<ScalingManager>(relaxed = true)
    private val android = mockk<AndroidActionExecutor>(relaxed = true)
    private val frame = mockk<Bitmap>(relaxed = true)
    private fun rule(conditions: List<Condition>, operator: Int = AND) = RuleEvent(eventId, id(20), "Draft", operator,
        listOf(Pause(id(4), eventId, "Wait", 0, 1)), conditions)
    private fun processor(event: RuleEvent): ScenarioProcessor {
        every { scaling.getScreenConditionScalingInfo(color) } returns ScreenConditionScalingInfo.Color(color, color.detectionArea)
        every { scaling.scaleUpDetectionResult(any()) } answers { firstArg<Point>() }
        every { detector.detectColor(any(), any(), any()) } returns DetectionResult(true)
        return ScenarioProcessor(detector, scaling, false,listOf(event),
            listOf(Counter("count", 3.0, id(20))), { _, _, _ -> null }, android,
            onStopRequested = {}, progressListener = null, strictExecution = true).also {
            it.onScenarioStart(ApplicationProvider.getApplicationContext<Context>())
        }
    }
    @Test fun `debug verifies every AND condition even after an early failure`() = runTest {
        val event = rule(listOf(color, counter)); val p = processor(event)
        every { detector.detectColor(any(), any(), any()) } returns DetectionResult(false)
        val (fulfilled, results) = p.checkDebugConditions(event, frame)
        assertFalse(fulfilled); assertEquals(listOf(false, true), results.map { it.isFulfilled })
        coVerify(exactly = 0) { android.dispatchGesture(any()) }
        verify(exactly = 1) { detector.releaseScreenBitmap(frame) }; p.onScenarioEnd()
    }
    @Test fun `debug verifies every OR condition while retaining the OR decision`() = runTest {
        val event = rule(listOf(color, counter), OR); val p = processor(event)
        val (fulfilled, results) = p.checkDebugConditions(event, frame)
        assertTrue(fulfilled); assertEquals(2, results.size); p.onScenarioEnd()
    }
    @Test fun `conditionless checks do not bind or release native screen bitmaps`() = runTest {
        val event = rule(emptyList()); val p = processor(event)
        assertTrue(p.checkDebugConditions(event, frame).first)
        verify(exactly = 0) { detector.setScreenBitmap(any()) }
        verify(exactly = 0) { detector.releaseScreenBitmap(any()) }; p.onScenarioEnd()
    }
    @Test fun `a missing frame fails rather than claiming a visual condition was checked`() = runTest {
        val event = rule(listOf(color)); val p = processor(event)
        try { p.checkDebugConditions(event, null); fail("Missing image accepted") }
        catch (_: IllegalStateException) { }
        verify(exactly = 0) { detector.releaseScreenBitmap(any()) }
        assertTrue(p.checkDebugConditions(event, frame).first); p.onScenarioEnd()
    }
    @Test fun `runtime counters are retained across debug steps and checks`() = runTest {
        val event = rule(listOf(counter)); val p = processor(event)
        assertTrue(p.checkDebugConditions(event, null).first)
        p.executeDebugAction(event, ChangeCounter(id(8), eventId, "Add", 0, "count",
            ChangeCounter.OperationType.ADD, CounterOperationValue.Number(1.0)))
        assertFalse(p.checkDebugConditions(event, null).first); p.onScenarioEnd()
    }
    @Test fun `counters created while editing join the runtime without resetting existing values`() = runTest {
        val event = rule(emptyList()); val p = processor(event)
        p.processingState.setCounterValue("count", 9.0)
        p.updateDebugCounters(listOf(Counter("count", 3.0, id(20)), Counter("new", 2.0, id(20))))
        p.executeDebugAction(event, ChangeCounter(id(8), eventId, "Add", 0, "new",
            ChangeCounter.OperationType.ADD, CounterOperationValue.Number(1.0)))
        assertEquals(9.0, p.processingState.getCounterValue("count")!!, .0)
        assertEquals(3.0, p.processingState.getCounterValue("new")!!, .0)
        p.onScenarioEnd()
    }
    @Test fun `detected position clicks resolve unsaved temporary condition identifiers`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val event = rule(listOf(color)); val p = processor(event)
        try {
            coEvery { android.dispatchGestureWithResult(any()) } returns true
            assertTrue(p.checkDebugConditions(event, frame).first)
            p.executeDebugAction(event, Click(id(5), eventId, "Click", 0, 1,
                Click.PositionType.ON_DETECTED_CONDITION, clickOnConditionId = color.id))
            coVerify(exactly = 1) { android.dispatchGestureWithResult(any()) }
        } finally { p.onScenarioEnd(); Dispatchers.resetMain() }
    }
    @Test fun `gesture rejection becomes a retryable debug failure`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val event = rule(emptyList()); val p = processor(event)
        try {
            coEvery { android.dispatchGestureWithResult(any()) } returns false
            val click = Click(id(5), eventId, "Click", 0, 1, Click.PositionType.USER_SELECTED, Point(10, 10))
            try { p.executeDebugAction(event, click); fail("Rejected gesture accepted") }
            catch (_: IllegalStateException) { }
            coVerify(exactly = 1) { android.dispatchGestureWithResult(any()) }
            coVerify(exactly = 0) { android.dispatchGesture(any()) }
        } finally { p.onScenarioEnd(); Dispatchers.resetMain() }
    }
    @Test fun `a missing text input does not silently complete the debug step`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val event = rule(emptyList()); val p = processor(event)
        try {
            every { android.writeTextOnFocusedItemWithResult(any(), any()) } returns false
            try { p.executeDebugAction(event, SetText(id(5), eventId, "Text", 0, "Hello", false)); fail("Rejected text accepted") }
            catch (_: IllegalStateException) { }
            verify(exactly = 1) { android.writeTextOnFocusedItemWithResult("Hello", false) }
        } finally { p.onScenarioEnd(); Dispatchers.resetMain() }
    }
    @Test fun `rejected system navigation is reported as a debug failure`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val event = rule(emptyList()); val p = processor(event)
        try {
            every { android.performGlobalActionWithResult(any()) } returns false
            try { p.executeDebugAction(event, SystemAction(id(5), eventId, "Home", 0, SystemAction.Type.HOME)); fail("Rejected navigation accepted") }
            catch (_: IllegalStateException) { }
        } finally { p.onScenarioEnd(); Dispatchers.resetMain() }
    }
    @Test fun `unsaved notification actions keep distinct runtime identifiers`() = runTest {
        val event = rule(emptyList()).copy(id = Identifier(id = -10, asTemporary = true))
        val p = processor(event)
        p.executeDebugAction(event, Notification(Identifier(id = -5, asTemporary = true), event.id,
            "First", 0, "First message", 3))
        p.executeDebugAction(event, Notification(Identifier(id = -6, asTemporary = true), event.id,
            "Second", 1, "Second message", 3))
        verify(exactly = 1) { android.postNotification(match { it.actionId == -5L && it.eventId == -10L }) }
        verify(exactly = 1) { android.postNotification(match { it.actionId == -6L && it.eventId == -10L }) }
        p.onScenarioEnd()
    }
}
