package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.domain.*
import io.mockk.mockk
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class RuleDebugSequenceTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private fun rule(n: Long, priority: Int = n.toInt(), enabled: Boolean = true) =
        RuleEvent(id(n), id(100), "Rule $n", AND,
            listOf(ChangeCounter(id(n * 10), id(n), "Add", 0, "count", ChangeCounter.OperationType.ADD,
                CounterOperationValue.Number(1.0))), enabledOnStart = enabled, priority = priority)

    private fun processor(rules: List<RuleEvent>, clock: () -> Long = System::currentTimeMillis) = ScenarioProcessor(null, mockk(relaxed = true), false,rules, listOf(Counter("count", 0.0, id(100))), { _, _, _ -> null },
        mockk<AndroidActionExecutor>(relaxed = true), onStopRequested = {}, progressListener = null,
        strictExecution = true, clock = clock).also { it.onScenarioStart(ApplicationProvider.getApplicationContext<Context>()) }

    private fun TestScope.run(s: RuleDebugSession, p: ScenarioProcessor) = backgroundScope.launch {
        s.run({ p.checkDebugConditions(s.state.value.event, null, s.state.value.mode == RuleDebugMode.SEQUENCE) },
            p::executeDebugAction, p::ruleSkipReason, p::completeDebugRule, p::endDebugRound)
    }
    private fun TestScope.step(s: RuleDebugSession) { assertTrue(s.next()); runCurrent() }

    @Test fun `sequence follows priority and every condition action and transition remains paused`() = runTest {
        val first = rule(1, priority = 0); val second = rule(2, priority = 1)
        val p = processor(listOf(second, first)); val s = RuleDebugSession(listOf(second, first))
        try {
            run(s, p); runCurrent()
            assertEquals(first.id, s.state.value.event.id); assertEquals(0.0, p.processingState.getCounterValue("count")!!, .0)
            step(s); assertEquals(RuleDebugPhase.ACTIONS, s.state.value.phase)
            assertEquals(0.0, p.processingState.getCounterValue("count")!!, .0)
            step(s); assertEquals(RuleDebugPhase.NEXT_RULE, s.state.value.phase)
            assertEquals(1.0, p.processingState.getCounterValue("count")!!, .0)
            step(s); assertEquals(second.id, s.state.value.event.id)
            assertEquals(RuleDebugPhase.CONDITIONS, s.state.value.phase)
            step(s); step(s); step(s)
            assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase)
            assertFalse(s.next()); assertEquals(2.0, p.processingState.getCounterValue("count")!!, .0)
            assertEquals(2, s.state.value.results.size)
        } finally { s.stop(); p.onScenarioEnd() }
    }

    @Test fun `false condition preserves its result and permits checking the next rule`() = runTest {
        val first = rule(1).copy(conditions = listOf(TriggerCondition.OnCounterCountReached(id(99), id(1),
            "Need five", "count", ComparisonOperation.EQUALS, CounterOperationValue.Number(5.0))))
        val p = processor(listOf(first, rule(2))); val s = RuleDebugSession(listOf(first, rule(2)))
        try {
            run(s, p); runCurrent(); step(s)
            assertEquals(false, s.state.value.conditionsFulfilled); assertEquals(RuleDebugPhase.NEXT_RULE, s.state.value.phase)
            assertEquals(0.0, p.processingState.getCounterValue("count")!!, .0)
            step(s); assertEquals(id(2), s.state.value.event.id)
            assertEquals(false, s.state.value.results.single().fulfilled)
            step(s); step(s)
            assertEquals(1.0, p.processingState.getCounterValue("count")!!, .0)
        } finally { s.stop(); p.onScenarioEnd() }
    }

    @Test fun `an earlier rule enables a later rule and passes its updated counter`() = runTest {
        val first = rule(1).copy(actions = rule(1).actions + ToggleEvent(id(11), id(1), "Enable second", 1,
            eventToggles = listOf(EventToggle(id(12), id(11), id(2), ToggleEvent.ToggleType.ENABLE))))
        val second = rule(2, enabled = false).copy(conditions = listOf(TriggerCondition.OnCounterCountReached(id(99), id(2),
            "Need one", "count", ComparisonOperation.EQUALS, CounterOperationValue.Number(1.0))))
        val p = processor(listOf(first, second)); val s = RuleDebugSession(listOf(first, second))
        try {
            run(s, p); runCurrent(); repeat(4) { step(s) }
            assertEquals(second.id, s.state.value.event.id)
            step(s); assertEquals(RuleDebugPhase.ACTIONS, s.state.value.phase)
            step(s); assertEquals(2.0, p.processingState.getCounterValue("count")!!, .0)
        } finally { s.stop(); p.onScenarioEnd() }
    }

    @Test fun `disabled and exhausted rules do not execute and cooldown survives round changes`() = runTest {
        val first = rule(1).copy(cooldownMs = 60_000, isRepeatInfinite = true)
        val second = rule(2, enabled = false)
        val p = processor(listOf(first, second)); val s = RuleDebugSession(listOf(first, second))
        try {
            run(s, p); runCurrent(); repeat(3) { step(s) }; step(s)
            assertEquals(RuleDebugSkipReason.DISABLED, s.state.value.skipReason)
            step(s); assertEquals(RuleDebugPhase.ROUND_COMPLETED, s.state.value.phase)
            assertEquals(1.0, p.processingState.getCounterValue("count")!!, .0)
            step(s); assertEquals(2L, s.state.value.round); assertEquals(RuleDebugPhase.CONDITIONS, s.state.value.phase)
            step(s); assertEquals(RuleDebugSkipReason.COOLDOWN, s.state.value.skipReason)
            assertEquals(1.0, p.processingState.getCounterValue("count")!!, .0)
            p.processingState.removeCooldown(first)
            repeat(3) { step(s) }; step(s); step(s)
            assertEquals(RuleDebugPhase.ACTIONS, s.state.value.phase)
        } finally { s.stop(); p.onScenarioEnd() }
    }

    @Test fun `single-rule selection retains drafts and never runs another rule`() = runTest {
        val first = rule(1); val second = rule(2)
        val p = processor(listOf(first, second)); val s = RuleDebugSession(listOf(first, second))
        try {
            run(s, p); runCurrent(); assertTrue(s.selectSingleRule(second.id))
            assertEquals(RuleDebugMode.SINGLE, s.state.value.mode)
            step(s); assertTrue(s.beginEdit())
            val action = second.actions.single().copyBase(name = "Edited")
            assertTrue(s.finishEdit(listOf(action), action.id))
            step(s); assertEquals(RuleDebugPhase.COMPLETED, s.state.value.phase); assertFalse(s.next())
            assertTrue(s.selectSequence()); assertEquals(first.id, s.state.value.event.id)
            assertEquals("Edited", s.editedEvents()[1].actions.single().name)
            assertEquals(1.0, p.processingState.getCounterValue("count")!!, .0)
        } finally { s.stop(); p.onScenarioEnd() }
    }

    @Test fun `one broadcast remains visible to both rules in the same round`() = runTest {
        val action = "com.xm.zidonghua.TEST_DEBUG_ROUND"
        fun broadcastRule(n: Long) = rule(n).copy(conditions = listOf(TriggerCondition.OnBroadcastReceived(id(n + 40), id(n), "Signal", action)))
        val rules = listOf(broadcastRule(1), broadcastRule(2))
        val p = processor(rules); val s = RuleDebugSession(rules)
        try {
            ApplicationProvider.getApplicationContext<Context>().sendBroadcast(Intent(action))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            run(s, p); runCurrent(); repeat(3) { step(s) }; step(s)
            assertEquals(RuleDebugPhase.ACTIONS, s.state.value.phase)
            step(s); assertEquals(2.0, p.processingState.getCounterValue("count")!!, .0)
        } finally { s.stop(); p.onScenarioEnd() }
    }

    @Test fun `broadcast received while paused is included by the next rule check`() = runTest {
        val action = "com.xm.zidonghua.TEST_DEBUG_LATE_SIGNAL"
        fun signal(n: Long) = rule(n).copy(conditions = listOf(
            TriggerCondition.OnBroadcastReceived(id(n + 40), id(n), "Signal", action)))
        val rules = listOf(rule(1), signal(2), signal(3))
        val p = processor(rules); val s = RuleDebugSession(rules)
        try {
            run(s, p); runCurrent(); repeat(3) { step(s) }
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.sendBroadcast(Intent(action))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            step(s)
            assertEquals(true, s.state.value.conditionsFulfilled)
            repeat(3) { step(s) }
            assertEquals(true, s.state.value.conditionsFulfilled)
        } finally { s.stop(); p.onScenarioEnd() }
    }

    @Test fun `timer becoming due while paused is refreshed by the next rule check`() = runTest {
        var now = 100_000L
        val timer = TriggerCondition.OnTimerReached(id(45), id(2), "Timer", 10_000, false)
        val rules = listOf(rule(1), rule(2).copy(conditions = listOf(timer)))
        val p = processor(rules) { now }; val s = RuleDebugSession(rules)
        try {
            run(s, p); runCurrent(); repeat(3) { step(s) }
            now += 20_000
            step(s)
            assertEquals(true, s.state.value.conditionsFulfilled)
        } finally { s.stop(); p.onScenarioEnd() }
    }
}
