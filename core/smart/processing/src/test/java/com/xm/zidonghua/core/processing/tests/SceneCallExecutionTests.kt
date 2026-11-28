package com.xm.zidonghua.core.processing.tests

import android.content.Context
import android.graphics.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.detection.*
import com.xm.zidonghua.core.processing.data.processor.*
import com.xm.zidonghua.core.processing.data.scaling.*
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
class SceneCallExecutionTests {
    private val id = Identifier(databaseId=12)
    private val eventId = Identifier(databaseId=3)
    private val macro = RunScene(Identifier(databaseId=4),eventId,"Call",0,id,"Target")
    private val scene = Scenario(id,"Target",720)
    private val rule = RuleEvent(eventId,id,"Rule",AND, listOf(Pause(Identifier(databaseId=5),eventId,"Pause",0,10)))
    private val repository=mockk<IRepository>(relaxed=true) {
        coEvery { getScenario(12) } returns scene
        coEvery { getRules(12) } returns listOf(rule)
        coEvery { getCounters(12) } returns emptyList()
    }
    private val executor=SceneActionExecutor(repository)

    @Test fun `child scene borrows Android state without clearing its parent notifications`() = runTest {
        val android=mockk<com.xm.zidonghua.core.common.actions.AndroidActionExecutor>(relaxed=true)
        val delivered=mutableListOf<String>()
        every { android.resetState() } answers { delivered.clear() }
        every { android.postNotification(any()) } answers {
            delivered += firstArg<com.xm.zidonghua.core.common.actions.model.ActionNotificationRequest>().message
        }
        val context=androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        executor.configure(1) { _,rules,counters ->
            val child=ScenarioProcessor(null,mockk(relaxed=true),false,rules,counters,
                { _,_,_->null },android,onStopRequested={},progressListener=null,sceneExecutor=executor)
            child.onScenarioStart(context)
            try { child.process() } finally { child.onScenarioEnd() }
        }
        val parentRule=rule.copy(scenarioId=Identifier(databaseId=1),actions=listOf(
            Notification(Identifier(databaseId=90),eventId,"Parent notice",0,"parent-message",3),macro))
        fun parent()=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(parentRule),emptyList(),
            { _,_,_->null },android,onStopRequested={},progressListener=null,sceneExecutor=executor)
        val parent=parent();parent.onScenarioStart(context)
        try {
            parent.process()
            assertEquals(listOf("parent-message"),delivered)
            verify(exactly=1) { android.resetState() }
        } finally { parent.onScenarioEnd() }
        // A genuinely new top-level run still resets the previous execution's state.
        parent()
        assertTrue(delivered.isEmpty())
        verify(exactly=2) { android.resetState() }
    }

    @Test fun `call completes before later actions and marks usage only after completion`() = runTest {
        val gate=CompletableDeferred<Unit>()
        executor.configure(1) { _,_,_->gate.await() }
        val job=launch { executor.execute(macro) };runCurrent()
        assertFalse(job.isCompleted)
        coVerify(exactly=0) { repository.markAsUsed(any()) }
        gate.complete(Unit);job.join()
        coVerify(exactly=1) { repository.markAsUsed(id) }
    }
    @Test fun `missing incomplete or unselected targets stop explicitly`() = runTest {
        executor.configure(1) { _,_,_->fail("Must not execute") }
        coEvery { repository.getScenario(12) } returns null
        assertTrue(runCatching { executor.execute(macro) }.exceptionOrNull() is AutomationExecutionException)
        coEvery { repository.getScenario(12) } returns scene
        coEvery { repository.getRules(12) } returns listOf(rule.copy(actions=emptyList()))
        assertTrue(runCatching { executor.execute(macro) }.exceptionOrNull() is AutomationExecutionException)
        assertTrue(runCatching { executor.execute(macro.copy(targetScenarioId=Identifier(tempId=12))) }.exceptionOrNull() is AutomationExecutionException)
        coVerify(exactly=0) { repository.markAsUsed(any()) }
    }
    @Test fun `self or indirect recursive calls are rejected before nested execution`() = runTest {
        executor.configure(12) { _,_,_->fail("Self call") }
        assertTrue(runCatching { executor.execute(macro) }.exceptionOrNull() is AutomationExecutionException)
        executor.configure(1) { _,_,_->executor.execute(macro) }
        assertTrue(runCatching { executor.execute(macro) }.exceptionOrNull() is AutomationExecutionException)
        coVerify(exactly=0) { repository.markAsUsed(any()) }
    }
    @Test fun `cancel or execution failure does not mark usage and releases call stack`() = runTest {
        executor.configure(1) { _,_,_->awaitCancellation() }
        val job=launch { executor.execute(macro) };runCurrent();job.cancelAndJoin()
        coVerify(exactly=0) { repository.markAsUsed(any()) }
        executor.configure(1) { _,_,_->throw IllegalStateException("Synthetic failure") }
        assertTrue(runCatching { executor.execute(macro) }.isFailure)
        executor.configure(1) { _,_,_-> }
        executor.execute(macro)
        coVerify(exactly=1) { repository.markAsUsed(id) }
    }
    @Test fun `a cleared environment cannot continue injecting`() = runTest {
        executor.configure(1) { _,_,_->fail("Closed environment") };executor.clear()
        assertTrue(runCatching { executor.execute(macro) }.exceptionOrNull() is AutomationExecutionException)
    }
    @Test fun `screen event preserves its detection frame while macro reads new recorder frames`() = runTest {
        val bitmap=Bitmap.createBitmap(1080,1920,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val condition=ScreenCondition.Image(Identifier(databaseId=10),eventId,"Image",0,true,10,"image",Rect(0,0,10,10),1,null)
        val detector=mockk<ImageDetector>(relaxed=true)
        var stable:Bitmap?=null
        every { detector.setScreenBitmap(any()) } answers { stable=firstArg() }
        every { detector.detectImage(any(),any(),any(),any(),any()) } returns DetectionResult(true)
        val scaling=mockk<ScalingManager>(relaxed=true) {
            every { getScreenConditionScalingInfo(condition) } returns ScreenConditionScalingInfo.Image(condition,condition.area,condition.area)
        }
        val sceneExecutor=mockk<SceneActionExecutor> {
            every { isCallingScene } returns false
            coEvery { execute(macro) } coAnswers {
                assertNotSame(bitmap,stable)
                bitmap.eraseColor(Color.RED)
                assertEquals(Color.BLUE,checkNotNull(stable).getPixel(0,0))
            }
        }
        val event=RuleEvent(eventId,Identifier(databaseId=1),"Screen",AND,listOf(macro),listOf(condition),true,0,false,0)
        val processor=ScenarioProcessor(detector,scaling,false,listOf(event),emptyList(),
            bitmapSupplier={ _,_,_->mockk(relaxed=true) },androidExecutor=mockk(relaxed=true),onStopRequested={},progressListener=null,sceneExecutor=sceneExecutor)
        processor.onScenarioStart(mockk<Context>(relaxed=true));processor.process(bitmap)
        coVerify(exactly=1) { sceneExecutor.execute(macro) }
        assertTrue(checkNotNull(stable).isRecycled)
        assertFalse(bitmap.isRecycled)
        processor.onScenarioEnd();bitmap.recycle()
    }
}
