package com.xm.zidonghua.core.processing.tests

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.domain.SmartProcessingListener
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class DirectRuleExecutionTests {
    @Test fun `a thousand sequential rules keep priority order and finish once without restarting at the first rule`() = runTest {
        val priorities = mutableListOf<Int>()
        every { listener.onEventActionsExecuted(any(), any()) } answers { priorities += firstArg<RuleEvent>().priority }
        val rules = (0 until 1000).reversed().map { index ->
            rule().copy(id = Identifier(databaseId = 100L + index), priority = index)
        }
        val p = ScenarioProcessor(null, mockk(relaxed = true), false, rules, listOf(Counter("n", 0.0, scene)),
            bitmapSupplier = { _, _, _ -> error("Direct rules cannot request bitmaps") },
            androidExecutor = mockk(relaxed = true), onStopRequested = {}, progressListener = listener)
        p.onScenarioStart(ApplicationProvider.getApplicationContext())
        try {
            repeat(rules.size) { assertTrue(p.process()) }
            assertEquals((0 until rules.size).toList(), priorities)
            assertEquals(1000.0, p.processingState.getCounterValue("n")!!, 0.0)
            assertTrue(p.processingState.areAllEventsDisabled())
            assertFalse(p.process())
        } finally { p.onScenarioEnd() }
    }

    private val event=Identifier(databaseId=1)
    private val scene=Identifier(databaseId=2)
    private val listener=mockk<SmartProcessingListener>(relaxed=true)
    private fun increment()=ChangeCounter(Identifier(databaseId=3),event,"Increment",0,"n",ChangeCounter.OperationType.ADD,CounterOperationValue.Number(1.0))
    private fun rule(count:Int=1,infinite:Boolean=false)=RuleEvent(event,scene,"Direct",AND,actions=listOf(increment()),repeatCount=count,isRepeatInfinite=infinite)
    private fun processor(rule:RuleEvent)=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(rule),listOf(Counter("n",0.0,scene)),
        bitmapSupplier={_,_,_->error("Direct rules cannot request bitmaps")},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=listener)
        .also { it.onScenarioStart(ApplicationProvider.getApplicationContext()) }

    @Test fun `unconditional rule runs its entire action group exactly N times without a frame`()=runTest {
        val p=processor(rule(3))
        try { repeat(6) { p.process() };assertEquals(3.0,p.processingState.getCounterValue("n")!!,0.0)
            assertFalse(p.processingState.isEventEnabled(1))
            verify(exactly=3) { listener.onEventActionsExecuted(any(),emptyList()) }
        } finally { p.onScenarioEnd() }
    }
    @Test fun `a fresh run initializes counts and counters again`()=runTest {
        repeat(2) { val p=processor(rule());try { repeat(3) { p.process() };assertEquals(1.0,p.processingState.getCounterValue("n")!!,0.0) } finally { p.onScenarioEnd() } }
    }
    @Test fun `infinite direct execution does not finish after the stored finite count`()=runTest {
        val p=processor(rule(infinite=true));try { repeat(5) { p.process() };assertEquals(5.0,p.processingState.getCounterValue("n")!!,0.0);assertTrue(p.processingState.isEventEnabled(1)) } finally { p.onScenarioEnd() }
    }
    @Test fun `disabled direct rule never runs`()=runTest {
        val p=processor(rule().copy(enabledOnStart=false));try { p.process();assertEquals(0.0,p.processingState.getCounterValue("n")!!,0.0) } finally { p.onScenarioEnd() }
    }
    @Test fun `cancelling a waiting group prevents later actions and does not consume its count`()=runTest {
        val p=processor(rule().copy(actions=listOf(Pause(Identifier(databaseId=4),event,"Wait",0,10000),increment())))
        try { val job=launch { p.process() };runCurrent();job.cancelAndJoin()
            assertTrue(p.processingState.isEventEnabled(1));assertEquals(0.0,p.processingState.getCounterValue("n")!!,0.0)
            verify(exactly=0) { listener.onEventActionsExecuted(any(),any()) }
        } finally { p.onScenarioEnd() }
    }
}
