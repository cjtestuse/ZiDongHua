package com.xm.zidonghua.core.processing.tests

import android.accessibilityservice.GestureDescription
import android.graphics.Point
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.*
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RuleRandomizationTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private val owner = id(10)
    private val scene = id(1)
    private val minimum = object : Random() { override fun nextBits(bitCount: Int) = 0 }
    private fun pause(n: Long = 3, duration: Long = 100) = Pause(id(n), owner, "Wait", n.toInt(), duration)
    private fun touch(n: Long) = Touch(id(n), owner, "Touch", gesture = TouchGesture(listOf(
        TouchStroke(0, listOf(TouchPoint(0, 100f, 200f), TouchPoint(300, 100f, 200f))))))
    private fun rule(actions: List<Action>, randomize: Boolean?) = RuleEvent(owner, scene, "Rule", AND, actions, randomize = randomize)

    @Test fun `scene default and rule overrides control positions and durations in normal and debug execution`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (strict in listOf(false, true)) for (default in listOf(false, true)) for (override in listOf(null, false, true)) {
                val android = mockk<AndroidActionExecutor>(relaxed = true)
                every { android.canBatchTouchActions() } returns false
                val gestures = mutableListOf<GestureDescription>()
                coEvery { android.dispatchGesture(capture(gestures)) } returns Unit
                coEvery { android.dispatchGestureWithResult(capture(gestures)) } returns true
                val click = Click(id(2), owner, "Click", 0, 100, Click.PositionType.USER_SELECTED, Point(100, 200))
                val swipe = Swipe(id(4), owner, "Swipe", 1, 100, Point(100, 200), Point(300, 400))
                val event = rule(listOf(click, swipe, pause()), override)
                val before = testScheduler.currentTime
                ActionExecutor(android, mockk(relaxed = true), default, strictExecution = strict, randomSource = minimum).executeActions(event)
                val shift = if (override ?: default) -5 else 0
                assertEquals((100 + shift).toLong(), testScheduler.currentTime - before)
                assertEquals(2, gestures.size)
                gestures.forEach { gesture ->
                    assertEquals((100 + shift).toLong(), gesture.getStroke(0).duration)
                    val bounds = RectF(); gesture.getStroke(0).path.computeBounds(bounds, true)
                    assertEquals((100 + shift).toFloat(), bounds.left, 0f)
                    assertEquals((200 + shift).toFloat(), bounds.top, 0f)
                }
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `one executor switches rules without leaking an earlier override`() = runTest {
        val android = mockk<AndroidActionExecutor>(relaxed = true)
        val executor = ActionExecutor(android, mockk(relaxed = true), true, randomSource = minimum)
        for ((override, expected) in listOf(false to 100L, true to 95L, null to 95L, false to 100L)) {
            val before = testScheduler.currentTime
            executor.executeAction(rule(emptyList(), override), pause())
            assertEquals(expected, testScheduler.currentTime - before)
        }
    }

    @Test fun `conditional branches inherit their rule override`() = runTest {
        val android = mockk<AndroidActionExecutor>(relaxed = true)
        for (override in listOf(false, true)) for (matches in listOf(false, true)) {
            val condition = TriggerCondition.OnCounterCountReached(id(4), owner, "Counter", "n",
                ComparisonOperation.GREATER_OR_EQUALS, CounterOperationValue.Number(if (matches) 0.0 else 1.0))
            val group = ConditionalActionGroup(id(5), owner, "Branch", conditionSet = ConditionSet(listOf(condition)),
                thenActions = listOf(pause()), elseActions = listOf(pause(n = 8, duration = 200)))
            val processor = ScenarioProcessor(null, mockk(relaxed = true), !override, listOf(rule(listOf(group), override)),
                listOf(Counter("n", 0.0, scene)), { _, _, _ -> null }, android,
                onStopRequested = {}, progressListener = null, randomSource = minimum)
            processor.onScenarioStart(ApplicationProvider.getApplicationContext())
            try {
                val before = testScheduler.currentTime
                processor.process()
                assertEquals((if (matches) 100L else 200L) - (if (override) 5L else 0L), testScheduler.currentTime - before)
            } finally { processor.onScenarioEnd() }
        }
    }

    @Test fun `merged recording randomizes independent gaps but preserves recorded stroke points`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            every { android.canBatchTouchActions() } returns true
            val sent = mutableListOf<TouchGesture>()
            coEvery { android.dispatchTouchGesture(capture(sent)) } returns true
            val first = touch(7); val second = touch(8)
            val source = listOf(first, pause(duration = 75), second)
            ActionExecutor(android, mockk(relaxed = true), false, randomSource = minimum).executeActions(rule(source, true))
            assertEquals(1, sent.size)
            assertEquals(670L, sent.single().durationMs)
            assertEquals(first.gesture!!.strokes.single().points, sent.single().strokes[0].points)
            assertEquals(second.gesture!!.strokes.single().points.map { it.copy(timeMs = it.timeMs + 370) }, sent.single().strokes[1].points)
            assertEquals(75L, (source[1] as Pause).pauseDuration!!)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `consecutive recording rules with different effective settings are never merged`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            every { android.canBatchTouchActions() } returns true
            val sent = mutableListOf<TouchGesture>()
            coEvery { android.dispatchTouchGesture(capture(sent)) } returns true
            val first = rule(listOf(touch(6)), false)
            val second = rule(listOf(pause(duration = 40), touch(7)), true).copy(id = id(20), priority = 1)
            val processor = ScenarioProcessor(null, mockk(relaxed = true), false, listOf(first, second), emptyList<Counter>(),
                { _, _, _ -> null }, android, onStopRequested = {}, progressListener = null, randomSource = minimum)
            processor.onScenarioStart(ApplicationProvider.getApplicationContext())
            try {
                val before = testScheduler.currentTime
                processor.process(); processor.process()
                assertEquals(2, sent.size)
                assertEquals(listOf(300L, 300L), sent.map { it.durationMs })
                assertEquals(35L, testScheduler.currentTime - before)
                assertFalse(processor.processingState.isEventEnabled(10))
                assertFalse(processor.processingState.isEventEnabled(20))
            } finally { processor.onScenarioEnd() }
        } finally { Dispatchers.resetMain() }
    }
}
