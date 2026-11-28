package com.xm.zidonghua.core.processing.tests

import android.graphics.Point
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.timing.*
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29])
class TimingExecutionContractTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private fun click(n:Long,r:Long)=Click(id(n),id(r),"Click",0,40,Click.PositionType.USER_SELECTED,Point(10,10))
    private fun rule(n:Long,vararg actions:Action)=RuleEvent(id(n),id(900),"Rule",AND,actions.toList(),priority=n.toInt())
    private fun report(rules:List<RuleEvent>)=ConfigurationTimingAnalyzer().analyze(ConfigurationTimingSnapshot(id(900),mapOf(id(900) to TimingScene(Scenario(id(900),"Scene",720),rules,listOf(Counter("n",0.0,id(900)))))))
    private fun TestScope.processor(rules:List<RuleEvent>,android:AndroidActionExecutor)=ScenarioProcessor(null,mockk(relaxed=true),false,rules,
        listOf(Counter("n",0.0,id(900))),{_,_,_->null},android,onStopRequested={},progressListener=null,clock={testScheduler.currentTime})
        .also{it.onScenarioStart(ApplicationProvider.getApplicationContext())}
    @Test fun `cross rule pause is real time and is the same buffer reported by review`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val times=mutableListOf<Long>();val android=mockk<AndroidActionExecutor>(relaxed=true)
        coEvery{android.dispatchGesture(any())} coAnswers {times+=testScheduler.currentTime}
        val first=rule(100,click(1,100),Pause(id(3),id(100),"Wait",1,350))
        val rules=listOf(first,rule(101,click(2,101)))
        val p=processor(rules,android)
        try {
            repeat(4){p.process()}
            assertEquals(listOf(0L,350L),times)
            assertTrue(report(rules).findings.any{it.target.actionId==id(2)&&it.reason==TimingReason.FIXED_BUFFER&&it.durationMs==350L})
        } finally {p.onScenarioEnd();Dispatchers.resetMain()}
    }
    @Test fun `counter wait that is already true takes no time and review retains the gap`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val times=mutableListOf<Long>();val android=mockk<AndroidActionExecutor>(relaxed=true)
        coEvery{android.dispatchGesture(any())} coAnswers {times+=testScheduler.currentTime}
        val set=ConditionSet(listOf(TriggerCondition.OnCounterCountReached(id(6),id(100),"Ready","n",ComparisonOperation.GREATER_OR_EQUALS,CounterOperationValue.Number(0.0))))
        val rules=listOf(rule(100,click(1,100),WaitCondition(id(5),id(100),"Wait",conditionSet=set),click(2,100)))
        val p=processor(rules,android)
        try {
            p.process();assertEquals(listOf(0L,0L),times)
            assertTrue(report(rules).findings.any{it.reason==TimingReason.MISSING_WAIT&&it.target.actionId==id(2)})
        } finally {p.onScenarioEnd();Dispatchers.resetMain()}
    }
    @Test fun `rule admission skips rather than delaying following actions`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val android=mockk<AndroidActionExecutor>(relaxed=true);var gestures=0
        coEvery{android.dispatchGesture(any())} coAnswers {gestures++}
        val gate=TriggerCondition.OnCounterCountReached(id(6),id(101),"Not yet","n",ComparisonOperation.GREATER_OR_EQUALS,CounterOperationValue.Number(1.0))
        val rules=listOf(rule(100,click(1,100)),rule(101,click(2,101)).copy(conditions=listOf(gate)),rule(102,click(3,102)))
        val p=processor(rules,android)
        try {
            repeat(4){p.process()};assertEquals(2,gestures);assertEquals(0L,testScheduler.currentTime)
            assertTrue(report(rules).findings.any{it.reason==TimingReason.MISSING_WAIT&&it.target.actionId==id(3)})
        } finally {p.onScenarioEnd();Dispatchers.resetMain()}
    }
}
