package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.detection.DetectionResult
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.*
import com.xm.zidonghua.core.processing.data.processor.state.*
import com.xm.zidonghua.core.processing.data.scaling.*
import com.xm.zidonghua.core.processing.domain.SmartProcessingListener
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class UnifiedRuleProcessingTests {
    private fun id(value:Long)=Identifier(databaseId=value)
    private val eventId=id(10)
    private val counter=TriggerCondition.OnCounterCountReached(id(1),eventId,"Counter","count",ComparisonOperation.EQUALS,CounterOperationValue.Number(3.0))
    private val color=ScreenCondition.Color(id(2),eventId,"Color",80,true,0,0,Rect(0,0,1,1))
    private val timer=TriggerCondition.OnTimerReached(id(3),eventId,"Timer",100,true)
    private val broadcast=TriggerCondition.OnBroadcastReceived(id(4),eventId,"Broadcast","test.UNIFIED_RULE")
    private val macro=RunScene(id(5),eventId,"Run",0,id(90),"Macro")
    private val bridge=mockk<SceneActionExecutor>(relaxed=true)
    private val detector=mockk<ImageDetector>(relaxed=true)
    private val scaling=mockk<ScalingManager>(relaxed=true)
    private val bitmap=mockk<Bitmap>(relaxed=true)
    private val listener=mockk<SmartProcessingListener>(relaxed=true)
    private fun rule(conditions:List<Condition>,operator:Int=AND,cooldown:Long=0)=RuleEvent(
        eventId,id(20),"Rule",operator,listOf(macro),conditions,cooldownMs=cooldown,isRepeatInfinite=true)
    private fun processor(rules:List<RuleEvent>):ScenarioProcessor {
        every { scaling.getScreenConditionScalingInfo(color) } returns ScreenConditionScalingInfo.Color(color,color.detectionArea)
        every { scaling.scaleUpDetectionResult(any()) } answers { firstArg<Point>() }
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(true)
        return ScenarioProcessor(detector,scaling,false,rules,listOf(Counter("count",3.0,id(20))),
            bitmapSupplier={_,_,_->null},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=listener,sceneExecutor=bridge)
            .also { it.onScenarioStart(ApplicationProvider.getApplicationContext()) }
    }
    @Test fun `mixed screen and counter conditions execute only when both pass`()=runTest {
        val p=processor(listOf(rule(listOf(color,counter))))
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(false)
        p.process(bitmap);coVerify(exactly=0) { bridge.execute(any()) }
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(true)
        p.process(bitmap);coVerify(exactly=1) { bridge.execute(macro) }
        verify { listener.onEventActionsExecuted(any(),match { it.size==2 && it.any { r->r is com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult.Trigger } }) }
        p.onScenarioEnd()
    }
    @Test fun `nonvisual rules use the same cooldown as visual rules`()=runTest {
        val p=processor(listOf(rule(listOf(counter),cooldown=Long.MAX_VALUE)))
        p.process(bitmap);p.process(bitmap)
        coVerify(exactly=1) { bridge.execute(macro) }
        assertTrue(p.processingState.isCooldownRunning(rule(listOf(counter),cooldown=Long.MAX_VALUE)))
        p.onScenarioEnd()
    }
    @Test fun `OR can execute through a counter branch while screen recognition fails`()=runTest {
        val p=processor(listOf(rule(listOf(color,counter),OR)))
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(false)
        p.process(bitmap);coVerify(exactly=1) { bridge.execute(macro) };p.onScenarioEnd()
    }
    @Test fun `common priorities and continue option control the whole rule list`()=runTest {
        val high=rule(listOf(counter)).copy(priority=0)
        val low=high.copy(id=id(11),priority=1,actions=listOf(macro.copy(name="Lower")))
        val p=processor(listOf(low,high))
        p.process(bitmap)
        coVerify(exactly=1) { bridge.execute(macro) };coVerify(exactly=0) { bridge.execute(match { it.name=="Lower" }) }
        p.onScenarioEnd()
        clearMocks(bridge,answers=false)
        val all=processor(listOf(low,high.copy(keepDetecting=true)))
        all.process(bitmap)
        coVerifyOrder { bridge.execute(macro);bridge.execute(match { it.name=="Lower" }) };all.onScenarioEnd()
    }
    @Test fun `periodic timer advances even when an earlier guard short circuits`() {
        val state=TimersState(listOf(rule(listOf(counter,timer))))
        state.onProcessingStarted();val end=state.getTimerEndMs(3)!!
        state.beginIteration(end+1)
        assertEquals(true,state.getTimerDue(3))
        assertEquals(end+101,state.getTimerEndMs(3))
        state.beginIteration(end+2)
        assertEquals(false,state.getTimerDue(3))
        state.beginIteration(end+10001)
        assertEquals(true,state.getTimerDue(3))
        state.beginIteration(end+10002)
        assertEquals(false,state.getTimerDue(3))
        state.onProcessingStopped()
    }
    @Test fun `single timer latches until the mixed rule can execute and is then consumed`()=runTest {
        val single=timer.copy(restartWhenReached=false)
        val p=processor(listOf(rule(listOf(color,single))))
        p.processingState.setTimerStartToNow(single.copy(durationMs=1));Thread.sleep(5)
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(false)
        p.process(bitmap);coVerify(exactly=0) { bridge.execute(any()) }
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(true)
        p.process(bitmap);p.process(bitmap)
        coVerify(exactly=1) { bridge.execute(macro) }
        assertNull(p.processingState.getTimerEndMs(3));p.onScenarioEnd()
    }
    @Test fun `broadcast signal is limited to its iteration and newly received signals survive cleanup`() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val state=BroadcastsState(listOf(rule(listOf(color,broadcast))))
        state.onProcessingStarted(context)
        context.sendBroadcast(Intent(broadcast.intentAction));shadowOf(Looper.getMainLooper()).idle()
        state.beginIteration();assertTrue(state.isBroadcastReceived(broadcast))
        context.sendBroadcast(Intent(broadcast.intentAction));shadowOf(Looper.getMainLooper()).idle()
        state.clearReceivedBroadcast();assertFalse(state.isBroadcastReceived(broadcast))
        state.beginIteration();assertTrue(state.isBroadcastReceived(broadcast))
        state.clearReceivedBroadcast();state.beginIteration();assertFalse(state.isBroadcastReceived(broadcast))
        state.onProcessingStopped()
    }
}
