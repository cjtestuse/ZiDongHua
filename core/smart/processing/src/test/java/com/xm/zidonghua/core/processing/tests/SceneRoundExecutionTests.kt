package com.xm.zidonghua.core.processing.tests

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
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
class SceneRoundExecutionTests {
    private fun id(n: Long) = Identifier(databaseId=n)
    private val scene = id(900)
    private fun rule(n: Long) = RuleEvent(id(n), scene, "Rule", AND, listOf(
        ChangeCounter(id(n+100),id(n),"Increment",0,"n",ChangeCounter.OperationType.ADD,CounterOperationValue.Number(1.0))),priority=n.toInt())
    private fun TestScope.processor(rules: List<RuleEvent>, rounds: Int = 3, infinite: Boolean = false,
        listener: SmartProcessingListener? = null, stopped: () -> Unit = {}) = ScenarioProcessor(null,mockk(relaxed=true),false,rules,
        listOf(Counter("n",0.0,scene)),{_,_,_->error("No screen needed")},mockk(relaxed=true),onStopRequested=stopped,
        progressListener=listener,clock={testScheduler.currentTime},executionCount=rounds,isExecutionInfinite=infinite)
        .also { it.onScenarioStart(ApplicationProvider.getApplicationContext()) }

    @Test fun `three scene rounds preserve ABC order and accumulate counters exactly once per rule`() = runTest {
        val order=mutableListOf<Long>(); val listener=mockk<SmartProcessingListener>(relaxed=true)
        every { listener.onEventActionsExecuted(any(),any()) } answers { order+=firstArg<RuleEvent>().getValidId() }
        var stopped=false;val p=processor(listOf(rule(1),rule(2),rule(3)),listener=listener,stopped={stopped=true})
        try {
            repeat(10) { p.process() }
            assertEquals(listOf(1L,2L,3L,1L,2L,3L,1L,2L,3L),order)
            assertEquals(9.0,p.processingState.getCounterValue("n")!!,0.0)
            assertEquals(3L,p.completedSceneRounds);assertTrue(stopped)
        } finally { p.onScenarioEnd() }
    }
    @Test fun `unmet conditions consume no scene round regardless of scan count`()=runTest {
        val gate=TriggerCondition.OnCounterCountReached(id(30),id(1),"Gate","n",ComparisonOperation.GREATER,CounterOperationValue.Number(100.0))
        val p=processor(listOf(rule(1).copy(conditions=listOf(gate))))
        try { repeat(50){assertFalse(p.process())};assertEquals(0L,p.completedSceneRounds);assertEquals(1L,p.sceneRound)
            p.processingState.setCounterValue("n",101.0);assertTrue(p.process())
        } finally {p.onScenarioEnd()}
    }
    @Test fun `unlimited scene repeats but an unlimited rule does not fabricate completed rounds`()=runTest {
        val p=processor(listOf(rule(1)),infinite=true)
        try { repeat(6){p.process()};assertEquals(6.0,p.processingState.getCounterValue("n")!!,0.0) } finally {p.onScenarioEnd()}
        val forever=processor(listOf(rule(1).copy(isRepeatInfinite=true)))
        try {repeat(20){forever.process()};assertEquals(0L,forever.completedSceneRounds);assertEquals(1L,forever.sceneRound)} finally {forever.onScenarioEnd()}
    }
    @Test fun `disabled initial rules stay disabled after each round and empty rounds stop without spinning`()=runTest {
        val order=mutableListOf<Long>();val listener=mockk<SmartProcessingListener>(relaxed=true)
        every {listener.onEventActionsExecuted(any(),any())} answers {order+=firstArg<RuleEvent>().getValidId()}
        val p=processor(listOf(rule(1),rule(2).copy(enabledOnStart=false)),listener=listener)
        try {repeat(6){p.process()};assertEquals(listOf(1L,1L,1L),order)} finally {p.onScenarioEnd()}
        var stops=0;val empty=processor(listOf(rule(1).copy(enabledOnStart=false)),infinite=true,stopped={stops++})
        try {assertFalse(empty.process());assertEquals(0L,empty.completedSceneRounds);assertEquals(1,stops)}finally{empty.onScenarioEnd()}
    }
    @Test fun `relative timer restarts in each scene round and cancellation never starts another round`()=runTest {
        val timer=TriggerCondition.OnTimerReached(id(30),id(1),"Delay",100,false)
        val p=processor(listOf(rule(1).copy(conditions=listOf(timer))),rounds=2)
        try {
            assertFalse(p.process());advanceTimeBy(101);assertTrue(p.process());assertFalse(p.process())
            assertEquals(1L,p.completedSceneRounds);assertEquals(2L,p.sceneRound)
            advanceTimeBy(101);assertTrue(p.process());p.process();assertEquals(2L,p.completedSceneRounds)
        } finally {p.onScenarioEnd()}
        val waiting=processor(listOf(rule(1).copy(actions=listOf(Pause(id(50),id(1),"Wait",0,10_000)))))
        try {val job=launch{waiting.process()};runCurrent();job.cancelAndJoin();assertEquals(0L,waiting.completedSceneRounds);assertEquals(1L,waiting.sceneRound)}finally{waiting.onScenarioEnd()}
    }
}
