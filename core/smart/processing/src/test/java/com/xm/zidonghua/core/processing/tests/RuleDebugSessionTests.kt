package com.xm.zidonghua.core.processing.tests

import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class RuleDebugSessionTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private fun pause(n: Long) = Pause(id(n), id(10), "Pause $n", n.toInt(), 1)
    private fun click(infinite: Boolean = false) = Click(id(1), id(10), "Click", 0, 1,
        Click.PositionType.USER_SELECTED, Point(10, 20), repeatCount = 3, isRepeatInfinite = infinite)
    private fun session(vararg actions: Action) = RuleDebugSession(RuleEvent(id(10), id(20), "Draft", AND,
        actions.toList(), repeatCount = 99, isRepeatInfinite = true))
    private fun TestScope.run(session: RuleDebugSession, execute: suspend (RuleEvent, Action) -> Unit = { _, _ -> }) =
        backgroundScope.launch { session.run({ true to emptyList() }, execute) }
    private fun TestScope.step(session: RuleDebugSession) { assertTrue(session.next()); runCurrent() }

    @Test fun `launch uncertainty is retained in debug history instead of a fabricated visible success`() = runTest {
        val s = session(pause(1))
        backgroundScope.launch { s.run({ true to emptyList() }, { _, _ -> },
            launchNoticeProvider = { com.xm.zidonghua.core.common.actions.ActivityLaunchStatus.PENDING }) }
        runCurrent(); step(s); step(s)
        assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
        assertNull(s.state.value.error)
        assertEquals(com.xm.zidonghua.core.common.actions.ActivityLaunchStatus.PENDING, s.state.value.history.single().launchNotice)
    }

    @Test fun `entry is paused and checking conditions never executes an action`() = runTest {
        val s = session(pause(1)); var calls = 0
        run(s) { _, _ -> calls++ }; runCurrent()
        assertEquals(0, calls); assertEquals(RuleDebugPhase.CONDITIONS, s.state.value.phase)
        step(s); assertEquals(0, calls); assertEquals(RuleDebugPhase.ACTIONS, s.state.value.phase)
        step(s); assertEquals(1, calls); assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
        assertFalse(s.next()); assertEquals(1, s.state.value.history.size)
    }
    @Test fun `unmet conditions stay paused and can be checked again`() = runTest {
        val s = session(pause(1)); var matched = false; var actions = 0
        backgroundScope.launch { s.run({ matched to emptyList() }, { _, _ -> actions++ }) }; runCurrent()
        step(s); assertEquals(false, s.state.value.conditionsFulfilled)
        assertEquals(RuleDebugPhase.CONDITIONS, s.state.value.phase); assertEquals(0, actions)
        matched = true; step(s); assertEquals(RuleDebugPhase.ACTIONS, s.state.value.phase)
        assertEquals(0, actions)
    }
    @Test fun `double confirmations do not queue work while a step is busy`() = runTest {
        val s = session(pause(1), pause(2)); var calls = 0
        run(s) { _, _ -> delay(1000); calls++ }; runCurrent(); step(s)
        assertTrue(s.next()); assertFalse(s.next()); runCurrent(); assertFalse(s.next())
        advanceTimeBy(1000); runCurrent()
        assertEquals(1, calls); assertEquals(1, s.state.value.actionIndex)
    }
    @Test fun `click repetitions require a separate confirmation for each injection`() = runTest {
        val s = session(click(), pause(2)); val executed = mutableListOf<Action>()
        run(s) { _, action -> executed += action }; runCurrent(); step(s)
        repeat(3) { i ->
            assertEquals((i + 1).toLong(), s.state.value.repetition); step(s)
            val click = executed.last() as Click
            assertEquals(1, click.repeatCount); assertFalse(click.isRepeatInfinite)
        }
        assertEquals(3, executed.size); assertEquals(1, s.state.value.actionIndex)
        assertEquals(3L, s.state.value.history.single().repetition)
    }
    @Test fun `swipe repetitions are also split into single injections`() = runTest {
        val swipe = Swipe(id(1), id(10), "Swipe", 0, 100, Point(1, 1), Point(2, 2), repeatCount = 2)
        val s = session(swipe); var calls = 0
        run(s) { _, action -> assertEquals(1, (action as Swipe).repeatCount); calls++ }
        runCurrent(); step(s); step(s); assertEquals(1, calls)
        step(s); assertEquals(2, calls); assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
    }
    @Test fun `infinite gesture repetitions stay on the current action with bounded results`() = runTest {
        val s = session(click(true), pause(2)); var calls = 0
        run(s) { _, _ -> calls++ }; runCurrent(); step(s)
        repeat(100) { step(s) }
        assertEquals(100, calls); assertEquals(0, s.state.value.actionIndex)
        assertEquals(101L, s.state.value.repetition); assertEquals(1, s.state.value.history.size)
        s.stop(); assertFalse(s.next())
    }
    @Test fun `failure keeps its cursor and retry does not replay previous actions`() = runTest {
        val s = session(pause(1), pause(2)); val calls = mutableListOf<Long>(); var fail = true
        run(s) { _, action -> calls += action.getValidId(); if (action.id == id(2) && fail) error("Rejected") }
        runCurrent(); step(s); step(s); step(s)
        assertEquals(listOf(1L, 2L), calls); assertEquals(1, s.state.value.actionIndex)
        assertEquals("Rejected", s.state.value.error); assertEquals(2, s.state.value.history.size)
        fail = false; step(s); assertEquals(listOf(1L, 2L, 2L), calls)
        assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
    }
    @Test fun `editing prevents execution and cancellation preserves the failed result`() = runTest {
        val s = session(pause(1)); run(s) { _, _ -> error("Failed") }; runCurrent(); step(s); step(s)
        assertTrue(s.beginEdit()); assertFalse(s.next()); assertFalse(s.beginEdit())
        s.cancelEdit(); assertEquals("Failed", s.state.value.error); assertTrue(s.state.value.canStep)
    }
    @Test fun `inserting before selects the new action without revisiting completed ones`() = runTest {
        val a = pause(1); val b = pause(2); val inserted = pause(3); val s = session(a, b)
        val calls = mutableListOf<Long>(); run(s) { _, it -> calls += it.getValidId() }; runCurrent(); step(s); step(s)
        assertTrue(s.beginEdit()); assertTrue(s.finishEdit(listOf(a, inserted, b), inserted.id))
        assertEquals(inserted.id, s.state.value.currentAction!!.id)
        assertEquals(listOf(1L), calls); step(s); step(s)
        assertEquals(listOf(1L, 3L, 2L), calls)
    }
    @Test fun `inserting after preserves an in progress repetition count`() = runTest {
        val a = click(); val b = pause(2); val s = session(a)
        run(s); runCurrent(); step(s); step(s)
        assertTrue(s.beginEdit()); assertTrue(s.finishEdit(listOf(a, b), a.id))
        assertEquals(2L, s.state.value.repetition); assertEquals(a.id, s.state.value.currentAction!!.id)
    }
    @Test fun `inserting before a partially repeated gesture resumes its next repetition afterwards`() = runTest {
        val a = click(); val inserted = pause(2); val s = session(a)
        run(s); runCurrent(); step(s); step(s)
        s.beginEdit(); s.finishEdit(listOf(inserted, a.copy(priority = 1)), inserted.id)
        assertEquals(inserted.id, s.state.value.currentAction!!.id)
        step(s)
        assertEquals(a.id, s.state.value.currentAction!!.id); assertEquals(2L, s.state.value.repetition)
    }
    @Test fun `invalid edits do not mutate the current draft`() = runTest {
        val a = pause(1); val s = session(a); run(s); runCurrent(); step(s); s.beginEdit()
        assertFalse(s.finishEdit(listOf(a.copy(pauseDuration = null)), a.id))
        assertEquals(a, s.state.value.currentAction); s.cancelEdit()
    }
    @Test fun `stopping during a delayed action cancels its remaining work`() = runTest {
        val s = session(pause(1)); var finished = false
        val job = run(s) { _, _ -> delay(1000); finished = true }; runCurrent(); step(s); step(s)
        s.stop(); advanceTimeBy(2000); runCurrent()
        assertFalse(finished); assertTrue(job.isCancelled); assertEquals(RuleDebugPhase.STOPPED, s.state.value.phase)
        assertFalse(s.finishEdit(emptyList(), null))
    }

    @Test fun `cancelling exit during a long action retains a usable pending cursor`() = runTest {
        val s = session(pause(1)); var calls = 0; var finished = 0
        val runner = run(s) { _, _ -> calls++; delay(1000); finished++ }
        runCurrent(); step(s); step(s)
        s.interruptStep(); runCurrent(); advanceTimeBy(1500); runCurrent()
        assertTrue(runner.isActive); assertEquals(0, finished)
        assertTrue(s.state.value.canEdit); assertTrue(s.state.value.canStep)
        assertEquals(0, s.state.value.actionIndex); assertTrue(s.state.value.history.isEmpty())
        step(s); advanceTimeBy(1000); runCurrent()
        assertEquals(2, calls); assertEquals(1, finished)
        assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
    }

    @Test fun `interrupting a queued confirmation never runs it or blocks the next one`() = runTest {
        val s = session(pause(1)); var calls = 0
        run(s) { _, _ -> calls++ }; runCurrent(); step(s)
        assertTrue(s.next()); s.interruptStep(); runCurrent()
        assertEquals(0, calls); assertTrue(s.state.value.canStep)
        step(s); assertEquals(1, calls)
    }
}
