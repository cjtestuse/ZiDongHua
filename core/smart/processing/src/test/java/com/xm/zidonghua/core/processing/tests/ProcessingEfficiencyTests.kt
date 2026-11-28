package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.detection.*
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.*
import com.xm.zidonghua.core.processing.data.processor.state.*
import com.xm.zidonghua.core.processing.data.scaling.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class ProcessingEfficiencyTests {
    private fun id(v:Long)=Identifier(databaseId=v)
    private val eventId=id(10)
    private val color=ScreenCondition.Color(id(2),eventId,"Color",80,true,0,0,Rect(0,0,1,1))
    private val detector=mockk<ImageDetector>(relaxed=true)
    private val scaling=mockk<ScalingManager>(relaxed=true)
    private val bitmap=mockk<Bitmap>(relaxed=true)
    private fun rule(conditions:List<Condition>,cooldown:Long=0)=RuleEvent(eventId,id(20),"Rule",AND,
        listOf(Pause(id(5),eventId,"Pause",0,1)),conditions,cooldownMs=cooldown,isRepeatInfinite=true)
    private fun processor(condition:ScreenCondition):ScenarioProcessor {
        every { scaling.scaleUpDetectionResult(any()) } answers { firstArg<Point>() }
        return ScenarioProcessor(detector,scaling,false,listOf(rule(listOf(condition))),emptyList(),
            bitmapSupplier={_,_,_->null},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null)
    }
    @Test fun `same captured frame performs native recognition and conversion once`()=runTest {
        every { scaling.getScreenConditionScalingInfo(color) } returns ScreenConditionScalingInfo.Color(color,color.detectionArea)
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(false)
        val p=processor(color)
        repeat(100) { assertFalse(p.process(bitmap,1)) }
        verify(exactly=1) { detector.detectColor(any(),any(),any()) }
        verify(exactly=1) { detector.setScreenBitmap(bitmap) }
        verify(exactly=1) { detector.releaseScreenBitmap(bitmap) }
        p.process(bitmap,2)
        verify(exactly=2) { detector.detectColor(any(),any(),any()) }
        p.process(bitmap)
        p.process(bitmap)
        verify(exactly=4) { detector.detectColor(any(),any(),any()) }
    }
    @Test fun `cached number recognition still compares the latest counter value`()=runTest {
        val number=ScreenCondition.Number(id(3),eventId,"Number",90,true,0,Rect(0,0,10,10),
            ComparisonOperation.EQUALS,CounterOperationValue.Counter("value"))
        every { scaling.getScreenConditionScalingInfo(number) } returns ScreenConditionScalingInfo.Number(number,number.detectionArea)
        every { detector.detectNumber(any(),any(),any()) } returns DetectionResult(true,numberDetected=3.0)
        val p=processor(number)
        p.updateDebugCounters(listOf(Counter("value",3.0,id(20))))
        assertTrue(p.process(bitmap,1))
        p.processingState.setCounterValue("value",4.0)
        assertFalse(p.process(bitmap,1))
        verify(exactly=1) { detector.detectNumber(any(),any(),any()) }
    }
    @Test fun `cached pixels do not suppress unconditional repeat actions`()=runTest {
        every { scaling.getScreenConditionScalingInfo(color) } returns ScreenConditionScalingInfo.Color(color,color.detectionArea)
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(true)
        val p=processor(color)
        repeat(5) { assertTrue(p.process(bitmap,1)) }
        verify(exactly=1) { detector.detectColor(any(),any(),any()) }
    }
    @Test fun `broadcast wait has no periodic timer and wakes for a signal arriving before await`()=runTest {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val signal=TriggerCondition.OnBroadcastReceived(id(4),eventId,"Broadcast","test.PERFORMANCE_WAKE")
        val state=ProcessingState(listOf(rule(listOf(signal))),emptyList())
        state.onProcessingStarted(context);state.beginIteration();state.clearIterationState()
        val wait=async { state.awaitChange() };runCurrent()
        advanceTimeBy(60_000);runCurrent();assertFalse(wait.isCompleted)
        context.sendBroadcast(Intent(signal.intentAction));shadowOf(Looper.getMainLooper()).idle();runCurrent()
        assertTrue(wait.isCompleted)
        state.beginIteration();assertTrue(state.isBroadcastReceived(signal));state.clearIterationState()
        context.sendBroadcast(Intent(signal.intentAction));shadowOf(Looper.getMainLooper()).idle()
        val raced=async { state.awaitChange() };runCurrent();assertTrue(raced.isCompleted)
        state.onProcessingStopped()
    }
    @Test fun `timer and cooldown waits use their nearest deadline and cancel promptly`()=runTest {
        val timer=TriggerCondition.OnTimerReached(id(4),eventId,"Timer",500,false)
        val state=ProcessingState(listOf(rule(listOf(timer),cooldown=200)),emptyList())
        state.onProcessingStarted(mockk(relaxed=true));state.startCooldownIfNeeded(rule(listOf(timer),cooldown=200))
        val wait=async { state.awaitChange() };runCurrent();advanceTimeBy(190);runCurrent();assertFalse(wait.isCompleted)
        advanceTimeBy(30);runCurrent();assertTrue(wait.isCompleted)
        val cancelled=launch { state.awaitChange() };runCurrent();cancelled.cancelAndJoin();assertTrue(cancelled.isCancelled)
        state.onProcessingStopped()
    }
    @Test fun `macro preceding a visual rule cannot overwrite that iterations captured pixels`()=runTest {
        val input=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        val macro=com.xm.zidonghua.core.domain.model.action.RunScene(id(7),id(11),"Macro",0,id(90),"Macro")
        val bridge=mockk<SceneActionExecutor>()
        every { bridge.isCallingScene } returns false
        coEvery { bridge.execute(macro) } answers { input.eraseColor(android.graphics.Color.BLUE) }
        every { scaling.getScreenConditionScalingInfo(color) } returns ScreenConditionScalingInfo.Color(color,color.detectionArea)
        every { detector.detectColor(any(),any(),any()) } returns DetectionResult(false)
        val first=rule(emptyList()).copy(id=id(11),priority=0,actions=listOf(macro),keepDetecting=true)
        val second=rule(listOf(color)).copy(priority=1)
        val p=ScenarioProcessor(detector,scaling,false,listOf(first,second),emptyList(),
            bitmapSupplier={_,_,_->null},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null,sceneExecutor=bridge)
        every { detector.setScreenBitmap(any()) } answers {
            assertEquals(android.graphics.Color.RED,firstArg<Bitmap>().getPixel(0,0))
        }
        p.process(input,1)
        assertEquals(android.graphics.Color.BLUE,input.getPixel(0,0))
        verify(exactly=1) { detector.setScreenBitmap(any()) }
        assertFalse(input.isRecycled)
        input.recycle()
    }

}
