package com.xm.zidonghua.core.processing.tests

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.data.processor.SceneActionExecutor
import com.xm.zidonghua.core.processing.data.processor.state.ProcessingState
import com.xm.zidonghua.core.processing.data.processor.state.TimersState
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class CalendarTimerTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private val utc=TimeZone.getTimeZone("UTC")
    private fun time(value:String)=SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT).apply { timeZone=utc }.parse(value)!!.time
    private var now=time("2026-10-22 07:59:50")
    private var zone=utc
    private val timer=TriggerCondition.OnTimerReached(id(4),id(3),"Plan",0,false,"0 8 * * *")
    private val macro=RunScene(id(5),id(3),"Run",0,id(90),"Safe test macro")
    private fun rule()=RuleEvent(id(3),id(1),"Plan rule",AND,listOf(macro),listOf(timer),isRepeatInfinite=true)
    private fun timers()=TimersState(listOf(rule()),{now},{zone}).also { it.onProcessingStarted() }
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    @Before fun receiverPermission() {
        shadowOf(context as Application).grantPermissions(context.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    @Test fun `calendar occurrence remains available for other conditions until success or minute end`() {
        val state=timers();assertEquals(time("2026-10-22 08:00:00"),state.getTimerEndMs(4))
        now=time("2026-10-22 08:00:00");state.beginIteration();assertEquals(true,state.getTimerDue(4))
        now+=30_000;state.beginIteration();assertEquals(true,state.getTimerDue(4))
        assertEquals(30_000L,state.nextDeadlineDelay(now))
        now+=30_000;state.beginIteration();assertEquals(false,state.getTimerDue(4))
        assertEquals(time("2026-10-23 08:00:00"),state.getTimerEndMs(4))
    }
    @Test fun `successful occurrence is consumed exactly once and does not disable a recurring plan`() {
        val state=timers();now=time("2026-10-22 08:00:00");state.beginIteration()
        state.consumeScheduledTimer(timer,state.getTimerEndMs(4));state.beginIteration()
        assertEquals(false,state.getTimerDue(4));assertEquals(time("2026-10-23 08:00:00"),state.getTimerEndMs(4))
        now=time("2026-10-23 08:00:00");state.beginIteration();assertEquals(true,state.getTimerDue(4))
    }
    @Test fun `missed old occurrences are skipped but a currently valid occurrence can be checked`() {
        val every=timer.copy(cronExpression="* * * * *")
        val state=TimersState(listOf(rule().copy(conditions=listOf(every))),{now},{zone}).also { it.onProcessingStarted() }
        now=time("2026-10-22 08:05:30");state.beginIteration();assertEquals(true,state.getTimerDue(4))
        assertEquals(time("2026-10-22 08:05:00"),state.getTimerEndMs(4))
        state.consumeScheduledTimer(every,state.getTimerEndMs(4));assertEquals(time("2026-10-22 08:06:00"),state.getTimerEndMs(4))
        val daily=timers();now=time("2026-10-24 09:00:00");daily.beginIteration();assertEquals(false,daily.getTimerDue(4))
        assertEquals(time("2026-10-25 08:00:00"),daily.getTimerEndMs(4))
    }
    @Test fun `activation and reenable do not replay a partially elapsed matching minute`() {
        now=time("2026-10-22 08:00:30");val state=timers();state.beginIteration();assertEquals(false,state.getTimerDue(4))
        assertEquals(time("2026-10-23 08:00:00"),state.getTimerEndMs(4))
        state.setTimerToDisabled(4);assertNull(state.getTimerEndMs(4))
        state.setTimerStartToNow(timer);state.beginIteration();assertEquals(false,state.getTimerDue(4))
    }
    @Test fun `time zone changes rebase the plan and clock rollback never repeats a consumed instant`() {
        val state=timers();zone=TimeZone.getTimeZone("Asia/Shanghai");state.onClockChanged()
        assertEquals(time("2026-10-23 00:00:00"),state.getTimerEndMs(4))
        zone=utc;state.onClockChanged();now=time("2026-10-22 08:00:00");state.beginIteration()
        state.consumeScheduledTimer(timer,state.getTimerEndMs(4));now=time("2026-10-22 07:00:00");state.onClockChanged()
        assertEquals(time("2026-10-23 08:00:00"),state.getTimerEndMs(4))
    }
    @Test fun `completing a disabled rule cannot resurrect its timer`() {
        val state=timers();now=time("2026-10-22 08:00:00");state.beginIteration();val occurrence=state.getTimerEndMs(4)
        state.setTimerToDisabled(4);state.consumeScheduledTimer(timer,occurrence);assertNull(state.getTimerEndMs(4))
        state.onProcessingStopped();assertNull(state.nextDeadlineDelay(now))
    }
    @Test fun `real processor executes a plan once and retains normal execution limits`()=runTest {
        val bridge=mockk<SceneActionExecutor>(relaxed=true)
        val p=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(rule()),emptyList(),
            bitmapSupplier={_,_,_->null},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null,
            sceneExecutor=bridge,clock={now},timeZone={zone})
        p.onScenarioStart(context);p.process()
        coVerify(exactly=0) { bridge.execute(any()) }
        now=time("2026-10-22 08:00:00");assertTrue(p.process());repeat(3) { assertFalse(p.process()) }
        coVerify(exactly=1) { bridge.execute(macro) };assertTrue(p.processingState.isEventEnabled(3))
        now=time("2026-10-23 08:00:00");assertTrue(p.process());coVerify(exactly=2) { bridge.execute(macro) };p.onScenarioEnd()
        now=time("2026-10-24 07:59:50")
        val finite=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(rule().copy(isRepeatInfinite=false,repeatCount=1)),emptyList(),
            bitmapSupplier={_,_,_->null},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null,
            sceneExecutor=bridge,clock={now},timeZone={zone})
        finite.onScenarioStart(context);now=time("2026-10-24 08:00:00");finite.process()
        assertFalse(finite.processingState.isEventEnabled(3));assertNull(finite.processingState.getTimerEndMs(4));finite.onScenarioEnd()
    }
    @Test fun `failed or cancelled actions leave the current occurrence retryable`()=runTest {
        val bridge=mockk<SceneActionExecutor>()
        every { bridge.isCallingScene } returns false
        coEvery { bridge.execute(macro) } coAnswers { awaitCancellation() }
        val p=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(rule()),emptyList(),
            bitmapSupplier={_,_,_->null},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null,
            sceneExecutor=bridge,clock={now},timeZone={zone})
        p.onScenarioStart(context);now=time("2026-10-22 08:00:00")
        val job=launch { p.process() };runCurrent();job.cancelAndJoin()
        assertEquals(time("2026-10-22 08:00:00"),p.processingState.getTimerEndMs(4));assertTrue(p.processingState.isEventEnabled(3));p.onScenarioEnd()
    }
    @Test fun `calendar waits do not poll and wake for clock or screen changes then unregister`()=runTest {
        now=time("2026-10-22 08:01:00")
        val state=ProcessingState(listOf(rule()),emptyList(),timersState=TimersState(listOf(rule()),{now},{zone}),clock={now})
        state.onProcessingStarted(context);state.beginIteration()
        val wait=async { state.awaitChange() };runCurrent();advanceTimeBy(60_000);runCurrent();assertFalse(wait.isCompleted)
        context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED));shadowOf(Looper.getMainLooper()).idle();runCurrent();assertTrue(wait.isCompleted)
        zone=TimeZone.getTimeZone("Asia/Shanghai");state.beginIteration();assertEquals(time("2026-10-23 00:00:00"),state.getTimerEndMs(4))
        val screen=async { state.awaitChange() };runCurrent();context.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON));shadowOf(Looper.getMainLooper()).idle();runCurrent();assertTrue(screen.isCompleted)
        state.onProcessingStopped();state.beginIteration()
        val stopped=async { state.awaitChange() };runCurrent();context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED));shadowOf(Looper.getMainLooper()).idle();runCurrent();assertFalse(stopped.isCompleted);stopped.cancelAndJoin()
    }
    @Test fun `a scene round reset does not replay the same calendar occurrence`() = runTest {
        val bridge=mockk<SceneActionExecutor>(relaxed=true)
        val p=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(rule().copy(isRepeatInfinite=false,repeatCount=1)),emptyList(),
            bitmapSupplier={_,_,_->null},androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null,
            sceneExecutor=bridge,clock={now},timeZone={zone},executionCount=2)
        p.onScenarioStart(context)
        try {
            now=time("2026-10-22 08:00:00");assertTrue(p.process());assertFalse(p.process())
            assertEquals(1L,p.completedSceneRounds);assertEquals(2L,p.sceneRound)
            repeat(5){assertFalse(p.process())};coVerify(exactly=1){bridge.execute(macro)}
            now=time("2026-10-23 08:00:00");assertTrue(p.process());p.process()
            coVerify(exactly=2){bridge.execute(macro)};assertEquals(2L,p.completedSceneRounds)
        }finally{p.onScenarioEnd()}
    }

}
