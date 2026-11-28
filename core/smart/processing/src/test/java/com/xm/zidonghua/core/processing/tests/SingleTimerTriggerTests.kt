package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.*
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
class SingleTimerTriggerTests {
    private val eventId=Identifier(databaseId=3)
    private val timer=TriggerCondition.OnTimerReached(Identifier(databaseId=4),eventId,"Timer",100,false)
    private val macro=RunScene(Identifier(databaseId=6),eventId,"Run",0,Identifier(databaseId=12),"Macro")
    private val bridge=mockk<SceneActionExecutor>(relaxed=true)
    private val bitmap=mockk<Bitmap>(relaxed=true)
    private fun processor(conditions:List<TriggerCondition> = listOf(timer)):ScenarioProcessor {
        val event=RuleEvent(eventId,Identifier(databaseId=1),"Timer event",AND,actions=listOf(macro),conditions=conditions, keepDetecting = true, isRepeatInfinite = true)
        return ScenarioProcessor(mockk(relaxed=true),mockk(relaxed=true),false,listOf(event),emptyList(),
            bitmapSupplier={ _,_,_->null },androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null,sceneExecutor=bridge)
            .also { it.onScenarioStart(mockk<Context>(relaxed=true)); conditions.filterIsInstance<TriggerCondition.OnTimerReached>().forEach { c->it.processingState.setTimerStartToNow(c.copy(durationMs=1)) }; Thread.sleep(5) }
    }
    @Test fun `single timer disables only after awaited actions finish`() = runTest {
        val gate=CompletableDeferred<Unit>()
        coEvery { bridge.execute(macro) } coAnswers { gate.await() }
        val processor=processor()
        val job=launch { processor.process(bitmap) };runCurrent()
        assertTrue(processor.processingState.isEventEnabled(3))
        assertFalse(job.isCompleted)
        gate.complete(Unit);advanceUntilIdle()
        assertFalse(processor.processingState.isEventEnabled(3))
        processor.process(bitmap)
        coVerify(exactly=1) { bridge.execute(macro) }
        processor.onScenarioEnd()
    }
    @Test fun `cancelled actions leave timer event enabled without marking completion`() = runTest {
        coEvery { bridge.execute(macro) } coAnswers { awaitCancellation() }
        val processor=processor();val job=launch { processor.process(bitmap) };runCurrent();job.cancelAndJoin()
        assertTrue(processor.processingState.isEventEnabled(3))
        processor.onScenarioEnd()
    }
    @Test fun `two AND timers latch the first until the second is ready`() = runTest {
        val later=timer.copy(id=Identifier(databaseId=5),durationMs=100000)
        val processor=processor(listOf(timer,later))
        processor.processingState.setTimerStartToNow(later)
        processor.process(bitmap)
        coVerify(exactly=0) { bridge.execute(any()) }
        assertTrue(processor.processingState.isEventEnabled(3))
        processor.processingState.setTimerStartToNow(later.copy(durationMs=1));Thread.sleep(5)
        processor.process(bitmap)
        coVerify(exactly=1) { bridge.execute(macro) }
        assertFalse(processor.processingState.isEventEnabled(3))
        processor.onScenarioEnd()
    }
    @Test fun `restarting timer keeps event enabled`() = runTest {
        val processor=processor(listOf(timer.copy(restartWhenReached=true)))
        processor.process(bitmap)
        coVerify(exactly=1) { bridge.execute(macro) }
        assertTrue(processor.processingState.isEventEnabled(3))
        processor.onScenarioEnd()
    }
    @Test fun `reenabling a single timer resets its countdown`() = runTest {
        val processor=processor();processor.process(bitmap)
        assertFalse(processor.processingState.isEventEnabled(3))
        processor.processingState.enableEvent(3)
        assertTrue(processor.processingState.isEventEnabled(3))
        processor.process(bitmap)
        coVerify(exactly=1) { bridge.execute(macro) }
        assertNotNull(processor.processingState.getTimerEndMs(4))
        processor.onScenarioEnd()
    }
}
