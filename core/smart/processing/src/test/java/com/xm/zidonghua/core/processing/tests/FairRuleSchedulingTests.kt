package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.domain.SmartProcessingListener
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class FairRuleSchedulingTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private val scene=id(100)
    private val listener=mockk<SmartProcessingListener>(relaxed=true)
    private fun rule(n:Long,infinite:Boolean=true,conditions:List<Condition> = emptyList(),cooldown:Long=0)=RuleEvent(
        id(n),scene,"Rule$n",AND,actions=listOf(ChangeCounter(id(n+10),id(n),"Increment",0,"n",ChangeCounter.OperationType.ADD,CounterOperationValue.Number(1.0))),
        conditions=conditions,priority=n.toInt(),isRepeatInfinite=infinite,cooldownMs=cooldown)
    private fun processor(vararg rules:RuleEvent)=ScenarioProcessor(null,mockk(relaxed=true),false,rules.toList(),listOf(Counter("n",0.0,scene)),
        bitmapSupplier={_,_,_->error("Not a visual scenario")},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=listener)
        .also { it.onScenarioStart(ApplicationProvider.getApplicationContext()) }
    @Test fun `infinite first rule cannot starve later rules and each round respects priority`()=runTest {
        val first=rule(1);val second=rule(2);val p=processor(second,first)
        try { repeat(6) { p.process() };assertEquals(6.0,p.processingState.getCounterValue("n")!!,0.0)
            verifyOrder { repeat(3) { listener.onEventActionsExecuted(first,emptyList());listener.onEventActionsExecuted(second,emptyList()) } }
        } finally {p.onScenarioEnd()}
    }
    @Test fun `conditions are rechecked before every execution rather than dispatching N groups blindly`()=runTest {
        val condition=TriggerCondition.OnCounterCountReached(id(30),id(1),"Equals zero","n",ComparisonOperation.EQUALS,CounterOperationValue.Number(0.0))
        val first=rule(1,infinite=false,conditions=listOf(condition)).copy(repeatCount=3)
        val p=processor(first)
        try {repeat(5) {p.process()};assertEquals(1.0,p.processingState.getCounterValue("n")!!,0.0);assertTrue(p.processingState.isEventEnabled(1))
            verify(exactly=1) {listener.onEventActionsExecuted(first,any())}
        } finally {p.onScenarioEnd()}
    }
    @Test fun `cooldown of an infinite direct rule never blocks its siblings`()=runTest {
        val first=rule(1,cooldown=Long.MAX_VALUE);val second=rule(2);val p=processor(first,second)
        try {repeat(6) {p.process()};verify(exactly=1) {listener.onEventActionsExecuted(first,any())};verify(atLeast=2) {listener.onEventActionsExecuted(second,any())}}
        finally {p.onScenarioEnd()}
    }
    @Test fun `broadcast snapshot reaches a later rule after earlier direct actions request a fresh iteration`()=runTest {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val condition=TriggerCondition.OnBroadcastReceived(id(31),id(2),"Signal","test.FAIR_ROUND")
        val first=rule(1);val second=rule(2,conditions=listOf(condition));val p=processor(first,second)
        try {context.sendBroadcast(Intent(condition.intentAction));shadowOf(Looper.getMainLooper()).idle();p.process();p.process();p.process();p.process()
            verify(exactly=1) {listener.onEventActionsExecuted(second,any())}
        } finally {p.onScenarioEnd()}
    }
    @Test fun `exhausted finite rule cannot regain its quota through a change enabled action`()=runTest {
        val first=rule(1,infinite=false);val p=processor(first)
        try {p.process();p.processingState.enableEvent(1);p.process();assertEquals(1.0,p.processingState.getCounterValue("n")!!,0.0);assertFalse(p.processingState.isEventEnabled(1))}
        finally {p.onScenarioEnd()}
    }
}
