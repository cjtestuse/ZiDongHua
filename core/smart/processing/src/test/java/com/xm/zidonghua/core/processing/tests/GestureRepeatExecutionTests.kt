package com.xm.zidonghua.core.processing.tests

import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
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
@Config(sdk=[29])
class GestureRepeatExecutionTests {
    private val id=Identifier(databaseId=1)
    private fun click(count:Int=3,infinite:Boolean=false)=Click(id,id,"Click",0,1,Click.PositionType.USER_SELECTED,Point(10,20),repeatCount=count,isRepeatInfinite=infinite,repeatDelayMs=100)
    private fun rule(action:Action)=RuleEvent(id,id,"Direct",AND,actions=listOf(action))
    @Test fun `three clicks include the last post action interval`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android=mockk<AndroidActionExecutor>(relaxed=true)
            val execution=ActionExecutor(android,ProcessingState(emptyList(),emptyList()),false)
            execution.executeActions(rule(click()))
            coVerify(exactly=3) { android.dispatchGesture(any()) };assertEquals(300L,currentTime)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun `swipe repetition uses the same execution and delay contract`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android=mockk<AndroidActionExecutor>(relaxed=true)
            val execution=ActionExecutor(android,ProcessingState(emptyList(),emptyList()),false)
            execution.executeActions(rule(Swipe(id,id,"Swipe",0,100,Point(1,2),Point(3,4),repeatCount=2,repeatDelayMs=75)))
            coVerify(exactly=2) { android.dispatchGesture(any()) };assertEquals(150L,currentTime)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun `infinite click cancellation never proceeds to the following action`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android=mockk<AndroidActionExecutor>(relaxed=true)
            val execution=ActionExecutor(android,ProcessingState(emptyList(),emptyList()),false)
            val event=rule(click(infinite=true)).copy(actions=listOf(click(infinite=true),SystemAction(Identifier(databaseId=2),id,"Home",1,SystemAction.Type.HOME)))
            val job=launch { execution.executeActions(event) };advanceTimeBy(350);runCurrent();job.cancelAndJoin()
            coVerify(exactly=4) { android.dispatchGesture(any()) };coVerify(exactly=0) { android.performGlobalAction(any()) }
        } finally { Dispatchers.resetMain() }
    }
}
