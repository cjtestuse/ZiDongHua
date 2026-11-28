package com.xm.zidonghua.core.common.actions.gesture

import android.accessibilityservice.GestureDescription
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.gesture.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalCoroutinesApi::class)
class TouchGestureExecutorTests {
    private suspend fun TestScope.replay(gesture: TouchGesture, dispatch: suspend (GestureDescription) -> Boolean) =
        replayTouchGestureTimed(gesture, { testScheduler.currentTime }, dispatch)
    private fun stroke(id: Int, begin: Long, end: Long, x: Float) = TouchStroke(id, listOf(TouchPoint(begin, x, 100f), TouchPoint(end, x, 100f)))
    @Test fun `two fingers dispatch together with continued contacts until their independent releases`() = runTest {
        val calls = mutableListOf<GestureDescription>()
        val gesture = TouchGesture(listOf(stroke(0, 0, 1000, 100f), stroke(1, 100, 900, 500f)))
        assertTrue(replay(gesture) { calls += it; true })
        assertTrue(calls.any { it.strokeCount == 2 })
        assertTrue(calls.any { g -> (0 until g.strokeCount).any { g.getStroke(it).willContinue() } })
        assertFalse(calls.last().getStroke(0).willContinue())
        assertEquals(1000L, testScheduler.currentTime)
    }
    @Test fun `left finger remains held across right hand tap lifetimes and Android duration limits`() = runTest {
        val gesture = TouchGesture(listOf(stroke(0, 0, 70_000, 100f), stroke(1, 1000, 1050, 500f), stroke(2, 2000, 2050, 500f)))
        var calls = 0; var shared = 0
        assertTrue(replay(gesture) { g ->
            calls++
            assertTrue((0 until g.strokeCount).all { g.getStroke(it).duration <= 250 })
            if (g.strokeCount == 2) shared++
            true
        })
        assertTrue(calls <= 6); assertEquals(2, shared); assertEquals(70_000L, testScheduler.currentTime)
    }

    @Test fun `joining pointer begins after the continuing pointer initial sample`() = runTest {
        val calls = mutableListOf<GestureDescription>()
        val gesture = TouchGesture(listOf(stroke(0, 0, 1000, 100f), stroke(1, 100, 200, 500f)))
        assertTrue(replay(gesture) { calls += it; true })
        val shared = calls.single { it.strokeCount == 2 }
        assertEquals(0L, shared.getStroke(0).startTime)
        assertEquals(1L, shared.getStroke(1).startTime)
        assertEquals(100L, shared.getStroke(0).duration)
        assertEquals(99L, shared.getStroke(1).duration)
    }
    @Test fun `stationary continued hold waits without dispatching an empty gesture`() = runTest {
        val calls = mutableListOf<GestureDescription>()
        assertTrue(replay(TouchGesture(listOf(stroke(0, 0, 70_500, 100f)))) { calls += it; true })
        assertEquals(2, calls.size)
        assertTrue(calls.first().getStroke(0).willContinue())
        assertFalse(calls.last().getStroke(0).willContinue())
        assertEquals(70_500L, testScheduler.currentTime)
    }
    @Test fun `subpixel changes that Android rounds away retain the last continued stroke`() = runTest {
        val calls = mutableListOf<GestureDescription>()
        val g = TouchGesture(listOf(TouchStroke(0, listOf(
            TouchPoint(0, 100.1f, 100.1f), TouchPoint(250, 100.2f, 100.2f),
            TouchPoint(500, 100.4f, 100.4f), TouchPoint(750, 110f, 110f),
        ))))
        assertTrue(replay(g) { calls += it; true })
        assertEquals(2, calls.size)
        assertEquals(750L, testScheduler.currentTime)
        val bounds = android.graphics.RectF()
        calls.first().getStroke(0).path.computeBounds(bounds, true)
        assertEquals(100f, bounds.left, 0f)
        assertEquals(100f, bounds.top, 0f)
    }
    @Test fun `callback overhead does not accumulate across moving continued segments`() = runTest {
        val g = TouchGesture(listOf(TouchStroke(0, listOf(TouchPoint(0, 100f, 100f), TouchPoint(2000, 900f, 100f)))))
        assertTrue(replay(g) { description ->
            delay(description.getStroke(0).duration + 25)
            true
        })
        assertEquals(2025L, testScheduler.currentTime)
    }
    @Test fun `stalled dispatcher releases the held contact without rushing later taps`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val calls = mutableListOf<GestureDescription>()
            val gesture = TouchGesture(listOf(stroke(0, 0, 5000, 100f), stroke(1, 1000, 1065, 500f)))
            assertFalse(replay(gesture) { g ->
                calls += g
                if (calls.size == 1) delay(2500)
                true
            })
            assertEquals(2, calls.size)
            assertTrue(calls.all { it.strokeCount == 1 })
            assertFalse(calls.last().getStroke(0).willContinue())
        } finally { Dispatchers.resetMain() }
    }
    @Test fun `motion pause and variable speed boundaries are retained`() {
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(TouchPoint(0, 100f, 100f),
            TouchPoint(100, 500f, 100f), TouchPoint(700, 500f, 100f), TouchPoint(1000, 600f, 200f)))))
        val times = touchPlaybackBoundaries(gesture)
        assertTrue(100L in times); assertTrue(700L in times)
    }
    @Test fun `failed dispatch stops immediately and releases remaining continued fingers`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val calls = mutableListOf<GestureDescription>()
            assertFalse(replay(TouchGesture(listOf(stroke(0, 0, 5000, 100f)))) { calls += it; calls.size != 1 })
            assertEquals(2, calls.size)
            assertFalse(calls.last().getStroke(0).willContinue())
            assertEquals(1, calls.last().getStroke(0).duration)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun `coroutine stop releases the held touch without executing later contacts`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val calls = mutableListOf<GestureDescription>()
            val testScope = this
            val job = launch { testScope.replay(TouchGesture(listOf(stroke(0, 0, 5000, 100f), stroke(1, 1000, 1050, 500f)))) {
                calls += it
                if (calls.size == 1) awaitCancellation()
                true
            } }
            runCurrent(); job.cancelAndJoin()
            assertEquals(2, calls.size); assertEquals(1, calls.last().strokeCount)
            assertFalse(calls.last().getStroke(0).willContinue())
        } finally { Dispatchers.resetMain() }
    }
}
