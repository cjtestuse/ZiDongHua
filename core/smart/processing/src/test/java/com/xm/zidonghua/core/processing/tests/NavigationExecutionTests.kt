package com.xm.zidonghua.core.processing.tests

import android.graphics.Point
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ActionExecutor
import com.xm.zidonghua.core.processing.data.processor.state.ProcessingState
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class NavigationExecutionTests {
    private val id = Identifier(databaseId = 1)
    private fun touch() = Touch(Identifier(databaseId = 2), id, "Touch", 1,
        gesture = TouchGesture(listOf(TouchStroke(0, listOf(TouchPoint(0, 100f, 200f), TouchPoint(100, 100f, 200f))))))

    @Test fun `slow system navigation leaves menu responsive and stopping prevents later input`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val android = mockk<AndroidActionExecutor>(relaxed = true)
        every { android.performGlobalActionWithResult(any()) } answers {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
            entered.countDown()
            check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
            true
        }
        val event = RuleEvent(id, id, "Navigation", AND, listOf(
            SystemAction(id, id, "Home", 0, SystemAction.Type.HOME), touch()))
        val executor = ActionExecutor(android, ProcessingState(listOf(event), emptyList()), false)
        val job = launch { executor.executeActions(event) }
        try {
            assertTrue(withContext(Dispatchers.IO) { entered.await(5, java.util.concurrent.TimeUnit.SECONDS) })
            var responsive = false
            launch(Dispatchers.Main) { responsive = true }
            runCurrent()
            assertTrue(responsive)
            job.cancel()
        } finally {
            release.countDown()
            job.join()
            Dispatchers.resetMain()
        }
        coVerify(exactly = 0) { android.dispatchTouchGesture(any()) }
    }

    @Test fun `text input and broadcast service requests also leave the menu main thread`() = runTest {
        val android = mockk<AndroidActionExecutor>(relaxed = true)
        every { android.writeTextOnFocusedItem(any(), any()) } answers {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
        }
        every { android.writeTextOnFocusedItemWithResult(any(), any()) } answers {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread()); true
        }
        every { android.sendBroadcast(any()) } answers {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
        }
        every { android.sendBroadcastWithResult(any()) } answers {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread()); true
        }
        val event = RuleEvent(id, id, "Service actions", AND, listOf(
            SetText(id, id, "Text", 0, "input", false),
            Intent(id, id, "Broadcast", 1, isAdvanced = true, isBroadcast = true,
                intentAction = "test.ACTION", flags = 0)))
        for (strict in listOf(false, true))
            ActionExecutor(android, ProcessingState(listOf(event), emptyList()), false, strictExecution = strict).executeActions(event)
        verify(exactly = 1) { android.writeTextOnFocusedItem("input", false) }
        verify(exactly = 1) { android.writeTextOnFocusedItemWithResult("input", false) }
        verify(exactly = 1) { android.sendBroadcast(any()) }
        verify(exactly = 1) { android.sendBroadcastWithResult(any()) }
    }

    @Test fun `three recorded rules preserve the configured timing without adding navigation delays`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            val homeTimes = mutableListOf<Long>(); var clickTime = -1L
            every { android.performGlobalActionWithResult(any()) } answers { homeTimes += testScheduler.currentTime; true }
            coEvery { android.awaitSystemNavigation() } coAnswers { delay(1000) }
            coEvery { android.dispatchGesture(any()) } coAnswers { clickTime=testScheduler.currentTime; delay(52) }
            val rules = listOf(
                RuleEvent(Identifier(databaseId=4),id,"First",AND,listOf(Pause(id,id,"Gap",0,50),SystemAction(id,id,"Home",1,SystemAction.Type.HOME))),
                RuleEvent(Identifier(databaseId=5),id,"Second",AND,listOf(Pause(id,id,"Gap",0,2300),Click(id,id,"Tap",1,52,Click.PositionType.USER_SELECTED,Point(100,200),null)),priority=1),
                RuleEvent(Identifier(databaseId=6),id,"Last",AND,listOf(Pause(id,id,"Gap",0,1700),SystemAction(id,id,"Home",1,SystemAction.Type.HOME)),priority=2))
            val processor=com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor(null,mockk(relaxed=true),false,rules,emptyList(),
                {_,_,_->error("No image conditions")},android,onStopRequested={},progressListener=null)
            processor.onScenarioStart(androidx.test.core.app.ApplicationProvider.getApplicationContext())
            try {
                repeat(4) { processor.process() }
                assertEquals(listOf(50L,4102L),homeTimes)
                assertEquals(2350L,clickTime)
                coVerify(exactly=1) { android.awaitSystemNavigation() }
            } finally { processor.onScenarioEnd() }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `screen conditions after navigation acquire a fresh borrowed frame`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val before=android.graphics.Bitmap.createBitmap(100,200,android.graphics.Bitmap.Config.ARGB_8888)
            val after=android.graphics.Bitmap.createBitmap(100,200,android.graphics.Bitmap.Config.ARGB_8888)
            val reference=android.graphics.Bitmap.createBitmap(10,10,android.graphics.Bitmap.Config.ARGB_8888)
            val condition=com.xm.zidonghua.core.domain.model.condition.ScreenCondition.Image(id,id,"Image",80,true,10,"fixture.png",
                android.graphics.Rect(0,0,10,10),com.xm.zidonghua.core.domain.model.WHOLE_SCREEN)
            val detector=mockk<com.xm.zidonghua.core.detection.ImageDetector>(relaxed=true) {
                every { detectImage(any(),any(),any(),any(),any()) } returns com.xm.zidonghua.core.detection.DetectionResult(true)
            }
            val scaling=mockk<com.xm.zidonghua.core.processing.data.scaling.ScalingManager>(relaxed=true) {
                every { getScreenConditionScalingInfo(condition) } returns com.xm.zidonghua.core.processing.data.scaling.ScreenConditionScalingInfo.Image(condition,condition.area,condition.area)
            }
            val android=mockk<AndroidActionExecutor>(relaxed=true)
            every { android.performGlobalActionWithResult(any()) } returns true
            coEvery { android.awaitSystemNavigation() } coAnswers { delay(600) }
            val rules=listOf(RuleEvent(Identifier(databaseId=4),id,"Navigate",AND,listOf(SystemAction(id,id,"Home",0,SystemAction.Type.HOME))),
                RuleEvent(Identifier(databaseId=5),id,"Recognize",AND,listOf(Pause(id,id,"Gap",0,1)),conditions=listOf(condition),priority=1))
            val processor=com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor(detector,scaling,false,rules,emptyList(),
                {_,_,_->reference},android,onStopRequested={},progressListener=null,frames={ assertEquals(600L,testScheduler.currentTime);after })
            processor.onScenarioStart(androidx.test.core.app.ApplicationProvider.getApplicationContext())
            try {
                processor.process(before);processor.process(before)
                verify(exactly=0) { detector.setScreenBitmap(before) }
                verify(exactly=1) { detector.setScreenBitmap(after) }
                verify(exactly=1) { detector.releaseScreenBitmap(after) }
                assertFalse(after.isRecycled);assertFalse(before.isRecycled)
            } finally { processor.onScenarioEnd();before.recycle();after.recycle();reference.recycle() }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `navigation settling overlaps explicit pauses across rule boundaries`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (pauseMs in listOf(100L, 2300L)) {
                val android = mockk<AndroidActionExecutor>(relaxed = true)
                every { android.performGlobalActionWithResult(any()) } returns true
                every { android.canBatchTouchActions() } returns true
                coEvery { android.awaitSystemNavigation() } coAnswers { delay(600) }
                var injected = -1L
                coEvery { android.dispatchTouchGesture(any()) } coAnswers { injected = testScheduler.currentTime; true }
                val executor = ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false)
                val start = testScheduler.currentTime
                executor.executeActions(RuleEvent(id, id, "Navigation", AND,
                    listOf(SystemAction(id, id, "Home", 0, SystemAction.Type.HOME))))
                assertEquals(start, testScheduler.currentTime)
                executor.executeActions(RuleEvent(id, id, "Recorded input", AND,
                    listOf(Pause(id, id, "Recorded gap", 0, pauseMs), touch())))
                assertEquals(start + maxOf(600, pauseMs), injected)
                coVerify(exactly = 1) { android.awaitSystemNavigation() }
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `navigation and pause cancellation prevents the next input`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            every { android.performGlobalActionWithResult(any()) } returns true
            coEvery { android.awaitSystemNavigation() } coAnswers { delay(600) }
            val actions = listOf(SystemAction(id,id,"Home",0,SystemAction.Type.HOME), Pause(id,id,"Gap",1,2300), touch())
            val job = launch {
                ActionExecutor(android, ProcessingState(emptyList(),emptyList()), false)
                    .executeActions(RuleEvent(id,id,"Rule",AND,actions))
            }
            advanceTimeBy(200); job.cancelAndJoin(); advanceUntilIdle()
            coVerify(exactly = 0) { android.dispatchTouchGesture(any()) }
            assertEquals(200L, testScheduler.currentTime)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `a navigation timeout during an overlapping pause stops playback`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            every { android.performGlobalActionWithResult(any()) } returns true
            coEvery { android.awaitSystemNavigation() } coAnswers { delay(600); error("Navigation not settled") }
            val result = runCatching {
                ActionExecutor(android, ProcessingState(emptyList(),emptyList()), false).executeActions(
                    RuleEvent(id,id,"Rule",AND,listOf(SystemAction(id,id,"Home",0,SystemAction.Type.HOME),
                        Pause(id,id,"Gap",1,2300),touch())))
            }
            assertTrue(result.isFailure)
            assertEquals(600L,testScheduler.currentTime)
            coVerify(exactly = 0) { android.dispatchTouchGesture(any()) }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `step debugging still completes navigation before advancing the step`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            every { android.performGlobalActionWithResult(any()) } returns true
            coEvery { android.awaitSystemNavigation() } coAnswers { delay(600) }
            ActionExecutor(android,ProcessingState(emptyList(),emptyList()),false,strictExecution=true)
                .executeAction(RuleEvent(id,id,"Rule",AND,emptyList()),SystemAction(id,id,"Home",0,SystemAction.Type.HOME))
            assertEquals(600L,testScheduler.currentTime)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `recorded navigation waits before both manually added final inputs in normal and debug execution`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (strict in listOf(false, true)) {
                val android = mockk<AndroidActionExecutor>(relaxed = true)
                every { android.performGlobalActionWithResult(any()) } returns true
                coEvery { android.awaitSystemNavigation() } coAnswers { delay(600) }
                val injected = mutableListOf<Long>()
                coEvery { android.dispatchTouchGesture(any()) } coAnswers {
                    injected += testScheduler.currentTime; delay(100); true
                }
                coEvery { android.dispatchGesture(any()) } coAnswers { injected += testScheduler.currentTime }
                coEvery { android.dispatchGestureWithResult(any()) } coAnswers { injected += testScheduler.currentTime; true }
                val actions = listOf(SystemAction(id, id, "Home", 0, SystemAction.Type.HOME), touch(),
                    Click(Identifier(databaseId = 3), id, "Click", 2, 50, Click.PositionType.USER_SELECTED, Point(200, 300), null))
                val started = testScheduler.currentTime
                ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false, strictExecution = strict)
                    .executeActions(RuleEvent(id, id, "Rule", AND, actions))
                assertEquals(listOf(started + 600, started + 700), injected)
                coVerify(exactly = 1) { android.awaitSystemNavigation() }
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `a navigation rejection stops later actions in both execution modes`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (strict in listOf(false, true)) {
                val android = mockk<AndroidActionExecutor>(relaxed = true)
                every { android.performGlobalActionWithResult(any()) } returns false
                val actions = listOf(SystemAction(id, id, "Home", 0, SystemAction.Type.HOME), touch())
                val result = runCatching { ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false,
                    strictExecution = strict).executeActions(RuleEvent(id, id, "Rule", AND, actions)) }
                assertTrue(result.isFailure)
                coVerify(exactly = 0) { android.dispatchTouchGesture(any()) }
                coVerify(exactly = 0) { android.awaitSystemNavigation() }
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `ordinary accessibility playback keeps independent touch actions separate`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            every { android.canBatchTouchActions() } returns false
            coEvery { android.dispatchTouchGesture(any()) } returns true
            val actions = listOf(touch(), Pause(id, id, "Gap", 2, 100), touch().copy(id = Identifier(databaseId = 4), priority = 3))
            ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false)
                .executeActions(RuleEvent(id, id, "Rule", AND, actions))
            coVerify(exactly = 2) { android.dispatchTouchGesture(match { it.strokes.size == 1 }) }
        } finally { Dispatchers.resetMain() }
    }
}
