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
class RuleDebugCompletedEditingTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private fun pause(n: Long) = Pause(id(n), id(10), "Pause $n", n.toInt(), 1)
    private fun event(actions: List<Action>) = RuleEvent(id(10), id(20), "Rule", AND, actions)
    private fun TestScope.step(s: RuleDebugSession) { assertTrue(s.next()); runCurrent() }

    @Test fun `completed action remains editable and cancellation retains the result and boundary`() = runTest {
        val last = pause(1); val s = RuleDebugSession(event(listOf(last))); var calls = 0
        backgroundScope.launch { s.run({ true to emptyList() }, { _, _ -> calls++ }) }
        runCurrent(); step(s); step(s)
        val completed = s.state.value
        assertNull(completed.currentAction); assertEquals(last, completed.editAction)
        assertTrue(completed.canEdit); assertFalse(completed.canStep)
        assertTrue(s.beginEdit()); assertFalse(s.next()); s.cancelEdit()
        assertEquals(completed, s.state.value); assertEquals(1, calls)
        s.stop(); assertFalse(s.beginEdit())
    }

    @Test fun `editing a completed action prepares just that action until explicitly confirmed`() = runTest {
        val first = pause(1); val last = pause(2); val s = RuleDebugSession(event(listOf(first, last)))
        val calls = mutableListOf<Action>()
        backgroundScope.launch { s.run({ true to emptyList() }, { _, action -> calls += action }) }
        runCurrent(); repeat(3) { step(s) }
        val changed = last.copy(name = "Changed", pauseDuration = 20)
        assertTrue(s.beginEdit()); assertTrue(s.finishEdit(listOf(first, changed), changed.id))
        assertEquals(listOf(first, last), calls); assertEquals(changed, s.state.value.currentAction)
        assertEquals(2, s.state.value.history.size)
        step(s)
        assertEquals(listOf(first, last, changed), calls); assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
        assertEquals(changed, s.state.value.editAction); assertTrue(s.beginEdit())
    }

    @Test fun `inserting after completion executes only appended steps and allows another insertion`() = runTest {
        val a = pause(1); val b = pause(2); val c = pause(3); val s = RuleDebugSession(event(listOf(a)))
        val calls = mutableListOf<Identifier>()
        backgroundScope.launch { s.run({ true to emptyList() }, { _, action -> calls += action.id }) }
        runCurrent(); step(s); step(s)
        s.beginEdit(); assertTrue(s.finishEdit(listOf(a, b), b.id)); assertEquals(listOf(a.id), calls)
        step(s); assertEquals(listOf(a.id, b.id), calls)
        s.beginEdit(); assertTrue(s.finishEdit(listOf(a, b, c), c.id)); step(s)
        assertEquals(listOf(a.id, b.id, c.id), calls); assertTrue(s.state.value.canEdit)
    }

    @Test fun `before insertion revalidates a completed repeated gesture from repetition one`() = runTest {
        val click = Click(id(1), id(10), "Click", 0, 1, Click.PositionType.USER_SELECTED,
            Point(10, 20), repeatCount = 3)
        val inserted = pause(2); val s = RuleDebugSession(event(listOf(click))); val calls = mutableListOf<Identifier>()
        backgroundScope.launch { s.run({ true to emptyList() }, { _, action -> calls += action.id }) }
        runCurrent(); repeat(4) { step(s) }
        assertTrue(s.beginEdit()); s.finishEdit(listOf(inserted, click.copy(priority = 1)), inserted.id)
        step(s); assertEquals(1L, s.state.value.repetition)
        repeat(3) { step(s) }
        assertEquals(listOf(id(1), id(1), id(1), id(2), id(1), id(1), id(1)), calls)
        assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
    }

    @Test fun `validating additions never settles a rule or round twice`() = runTest {
        val a = pause(1); val b = pause(2); val c = pause(3)
        val s = RuleDebugSession(listOf(event(listOf(a)))); var completions = 0; var boundaries = 0; var calls = 0
        backgroundScope.launch { s.run({ true to emptyList() }, { _, _ -> calls++ },
            onRuleCompleted = { completions++ }, onRoundBoundary = { boundaries++ }) }
        runCurrent(); step(s); step(s)
        assertEquals(1, completions); assertEquals(RuleDebugPhase.NEXT_RULE, s.state.value.phase)
        s.beginEdit(); s.finishEdit(listOf(a, b), b.id); step(s)
        assertEquals(1, completions); step(s)
        assertEquals(RuleDebugPhase.ROUND_COMPLETED, s.state.value.phase); assertEquals(2, boundaries)
        assertTrue(s.beginEdit()); s.finishEdit(listOf(a, b, c), c.id); step(s)
        assertEquals(RuleDebugPhase.ROUND_COMPLETED, s.state.value.phase)
        assertEquals(1, completions); assertEquals(2, boundaries); assertEquals(3, calls)
        step(s); assertEquals(2L, s.state.value.round); assertEquals(RuleDebugPhase.CONDITIONS, s.state.value.phase)
    }

    @Test fun `exhausted sequence remains editable without rechecking eligibility or restarting counters`() = runTest {
        val a = pause(1); val b = pause(2); val s = RuleDebugSession(listOf(event(listOf(a))))
        var completions = 0; var calls = 0
        backgroundScope.launch { s.run({ true to emptyList() }, { _, _ -> calls++ },
            eligibility = { if (completions > 0) RuleDebugSkipReason.LIMIT else null },
            onRuleCompleted = { completions++ }) }
        runCurrent(); repeat(3) { step(s) }
        assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase); assertTrue(s.beginEdit())
        s.finishEdit(listOf(a, b), b.id); step(s)
        assertEquals(1, completions); assertEquals(2, calls); assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
    }
}
