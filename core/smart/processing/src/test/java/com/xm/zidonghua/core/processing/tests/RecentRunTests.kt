package com.xm.zidonghua.core.processing.tests

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.data.*
import com.xm.zidonghua.core.processing.data.processor.*
import com.xm.zidonghua.core.processing.domain.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class RecentRunTests {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private fun id(n:Long)=Identifier(databaseId=n)
    private val scene=Scenario(id(1),"Private scene name",720)
    private val pause=Pause(id(3),id(2),"Secret action text",0,10)
    private fun rule(actions:List<Action>)=RuleEvent(id(2),scene.id,"Private rule",AND,actions)
    @Before fun clear() {context.getSharedPreferences("recent_run_results",0).edit().clear().commit()}
    private fun TestScope.engine(executor:AndroidActionExecutor=mockk(relaxed=true))=DetectorEngine(
        StandardTestDispatcher(testScheduler),mockk(relaxed=true),mockk(relaxed=true),mockk(relaxed=true),
        mockk(relaxed=true),executor,mockk(relaxed=true),mockk(relaxed=true),mockk(relaxed=true),mockk(relaxed=true))
    private fun processor(r:RuleEvent,trace:RunTrace)=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(r),
        listOf(Counter("n",0.0,scene.id)),{_,_,_->null},mockk(relaxed=true),onStopRequested={},progressListener=null,runTrace=trace)
        .also {it.onScenarioStart(context)}
    private fun wait(behavior:WaitTimeoutBehavior)=WaitCondition(id(4),id(2),"Secret recognized target",conditionSet=ConditionSet(listOf(
        TriggerCondition.OnCounterCountReached(id(5),id(2),"Private condition","n",ComparisonOperation.GREATER_OR_EQUALS,CounterOperationValue.Number(1.0)))),
        timeoutMs=100,checkIntervalMs=50,onTimeout=behavior)
    @Test fun `normal execution persists completed rule and action ids only`()=runTest {
        val engine=engine();engine.prepareWithoutScreenRecord();engine.startDetection(context,scene,listOf(rule(listOf(pause))),emptyList())
        advanceTimeBy(100);runCurrent()
        val report=RecentRunStore(context).get(1)!!
        assertEquals(DiagnosticReason.ALL_RULES_COMPLETE,report.reason);assertEquals(1L,report.ruleExecutions)
        assertTrue(report.entries.any {it.actionId==3L && it.completed})
        val raw=context.getSharedPreferences("recent_run_results",0).getString("results","")!!
        assertFalse(raw.contains("Secret"));assertFalse(raw.contains("Private"))
        engine.stopScreenRecord();advanceUntilIdle()
    }
    @Test fun `cancelled action is retained as interrupted rather than completed`()=runTest {
        val engine=engine();engine.prepareWithoutScreenRecord();engine.startDetection(context,scene,listOf(rule(listOf(pause.copy(pauseDuration=10000)))),emptyList())
        runCurrent();engine.stopDetection();advanceUntilIdle()
        val report=RecentRunStore(context).get(1)!!
        assertEquals(DiagnosticReason.USER_OR_CALLER_CANCELLED,report.reason)
        assertEquals(0L,report.ruleExecutions);assertFalse(report.entries.single().completed)
        engine.stopScreenRecord();advanceUntilIdle()
    }
    @Test fun `initialization failure before processor exists still provides a result`()=runTest {
        val executor=mockk<AndroidActionExecutor>(relaxed=true)
        coEvery {executor.beginTouchPlaybackSession()} throws AutomationExecutionException(DiagnosticReason.PERMISSION_DENIED,"Secret device detail")
        val engine=engine(executor);engine.prepareWithoutScreenRecord();engine.startDetection(context,scene,listOf(rule(listOf(pause))),emptyList())
        advanceUntilIdle()
        assertEquals(DiagnosticReason.PERMISSION_DENIED,RecentRunStore(context).get(1)!!.reason)
        engine.stopScreenRecord();advanceUntilIdle()
    }
    @Test fun `wait timeout stop and continue have distinct results and preserve runtime behavior`()=runTest {
        for(behavior in WaitTimeoutBehavior.entries) {
            val trace=RunTrace(1);val p=processor(rule(listOf(wait(behavior),pause)),trace)
            val failure=runCatching {p.process()}.exceptionOrNull()
            val report=trace.finish(if(failure==null) DiagnosticReason.ALL_RULES_COMPLETE else DiagnosticReason.TIMEOUT)
            val waitEntry=report.entries.first {it.actionId==4L}
            assertEquals(DiagnosticReason.TIMEOUT,waitEntry.reason)
            assertEquals(behavior==WaitTimeoutBehavior.CONTINUE,waitEntry.completed)
            assertEquals(behavior==WaitTimeoutBehavior.STOP,failure is AutomationExecutionException)
            assertEquals(behavior==WaitTimeoutBehavior.CONTINUE,report.entries.any {it.actionId==3L})
            p.onScenarioEnd()
        }
    }
    @Test fun `a skipped click is never reported as successfully processed`()=runTest {
        val trace=RunTrace(1);val click=Click(id(8),id(2),"Click",0,20,Click.PositionType.ON_DETECTED_CONDITION)
        val p=processor(rule(listOf(click)),trace);p.process()
        val row=trace.finish(DiagnosticReason.ALL_RULES_COMPLETE).entries.single()
        assertFalse(row.completed);assertEquals(DiagnosticReason.NO_CLICK_POSITION,row.reason);p.onScenarioEnd()
    }
    @Test fun `combined touch playback retains each source action and rule without extra dispatch`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gesture=com.xm.zidonghua.core.base.gesture.TouchGesture(listOf(com.xm.zidonghua.core.base.gesture.TouchStroke(0,listOf(
                com.xm.zidonghua.core.base.gesture.TouchPoint(0,50f,50f),com.xm.zidonghua.core.base.gesture.TouchPoint(10,50f,50f)))))
            val one=Touch(id(20),id(2),"First",gesture=gesture)
            val two=Touch(id(21),id(9),"Second",gesture=gesture)
            val executor=mockk<AndroidActionExecutor>(relaxed=true)
            every {executor.canBatchTouchActions()} returns true
            coEvery {executor.dispatchTouchGesture(any())} returns true
            val engine=engine(executor);engine.prepareWithoutScreenRecord()
            engine.startDetection(context,scene,listOf(rule(listOf(one)),rule(listOf(two)).copy(id=id(9),priority=1)),emptyList())
            advanceUntilIdle()
            val report=RecentRunStore(context).get(1)!!
            assertEquals(2L,report.ruleExecutions)
            assertEquals(setOf(2L to 20L,9L to 21L),report.entries.map {it.ruleId to it.actionId}.toSet())
            coVerify(exactly=1) {executor.dispatchTouchGesture(any())}
            engine.stopScreenRecord();advanceUntilIdle()
        } finally {Dispatchers.resetMain()}
    }
    @Test fun `single element previews do not replace the scene run result`()=runTest {
        val stored=RecentRun(1,100,200,DiagnosticReason.ALL_RULES_COMPLETE,99,emptyList())
        RecentRunStore(context).put(stored)
        val engine=engine();engine.prepareWithoutScreenRecord()
        engine.startDetection(context,scene,listOf(rule(listOf(pause))),emptyList(),recordResults=false)
        advanceUntilIdle()
        assertEquals(stored,RecentRunStore(context).get(1))
        engine.stopScreenRecord();advanceUntilIdle()
    }
    @Test fun `trace and persistence have fixed capacity and tolerate damaged local results`() {
        val trace=RunTrace(1,10)
        repeat(200) { n -> trace.gate(rule(listOf(pause)).copy(id=id(n+100L)),DiagnosticReason.CONDITIONS_UNMET);trace.action(rule(listOf(pause)),pause.copy(id=id(n+300L))) }
        val report=trace.finish(DiagnosticReason.USER_OR_CALLER_CANCELLED,100)
        assertEquals(70,report.entries.size)
        val store=RecentRunStore(context)
        repeat(12) {store.put(report.copy(sceneId=it+1L))}
        assertNull(store.get(1));assertNull(store.get(2));assertNotNull(RecentRunStore(context).get(12))
        context.getSharedPreferences("recent_run_results",0).edit().putString("results","broken json").commit()
        assertNull(store.get(12))
    }
}
