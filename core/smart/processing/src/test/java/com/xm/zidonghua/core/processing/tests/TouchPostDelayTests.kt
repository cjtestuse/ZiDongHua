package com.xm.zidonghua.core.processing.tests

import android.graphics.Point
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
@Config(sdk=[29])
class TouchPostDelayTests {
    private val owner=Identifier(databaseId=1)
    private fun id(n:Long)=Identifier(databaseId=n)
    private fun touch(n:Long=2)=Touch(id(n),owner,"Pinch",gesture=TouchGesture(listOf(
        TouchStroke(0,listOf(TouchPoint(0,100f,100f),TouchPoint(1000,50f,50f))),
        TouchStroke(1,listOf(TouchPoint(0,200f,200f),TouchPoint(1000,250f,250f))))))
    private fun rule(actions:List<Action>)=RuleEvent(owner,id(100),"Rule",AND,actions)
    @Test fun `configured post touch delay includes the last repetition and precedes the next click`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for(count in listOf(1,3)) for(strict in listOf(false,true)) {
                val android=mockk<AndroidActionExecutor>(relaxed=true)
                coEvery {android.dispatchTouchGesture(any())} coAnswers {delay(firstArg<TouchGesture>().durationMs);true}
                var clickedAt=-1L
                coEvery {android.dispatchGesture(any())} coAnswers {clickedAt=currentTime}
                coEvery {android.dispatchGestureWithResult(any())} coAnswers {clickedAt=currentTime;true}
                val execution=ActionExecutor(android,ProcessingState(emptyList(),emptyList()),false,strictExecution=strict)
                val start=currentTime
                execution.executeActions(rule(listOf(touch().copy(repeatCount=count,repeatDelayMs=120),
                    Click(id(3),owner,"Click",1,1,Click.PositionType.USER_SELECTED,Point(10,20)))))
                assertEquals(start+count*1120L,clickedAt)
                coVerify(exactly=count){android.dispatchTouchGesture(any())}
            }
        } finally {Dispatchers.resetMain()}
    }
    @Test fun `batched and individual touches preserve every configured delay and explicit pause`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for(batch in listOf(false,true)) {
                val android=mockk<AndroidActionExecutor>(relaxed=true)
                every {android.canBatchTouchActions()} returns batch
                val sent=mutableListOf<TouchGesture>()
                coEvery {android.dispatchTouchGesture(capture(sent))} coAnswers {delay(firstArg<TouchGesture>().durationMs);true}
                val execution=ActionExecutor(android,ProcessingState(emptyList(),emptyList()),false)
                val source=listOf(touch().copy(repeatDelayMs=120),Pause(id(3),owner,"Wait",1,30),touch(4).copy(repeatDelayMs=200))
                val start=currentTime;execution.executeActions(rule(source));assertEquals(2350L,currentTime-start)
                assertEquals(if(batch)1 else 2,sent.size)
                if(batch) assertEquals(1150L,sent.single().strokes[2].points.first().timeMs)
                assertEquals(120L,(source[0] as Touch).repeatDelayMs)
            }
        } finally {Dispatchers.resetMain()}
    }
    @Test fun `cancel during the final post touch wait closes the session and never clicks`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android=mockk<AndroidActionExecutor>(relaxed=true)
            coEvery {android.dispatchTouchGesture(any())} returns true
            val execution=ActionExecutor(android,ProcessingState(emptyList(),emptyList()),false)
            val job=launch {execution.executeActions(rule(listOf(touch().copy(repeatDelayMs=1000),
                Click(id(3),owner,"Click",1,1,Click.PositionType.USER_SELECTED,Point(10,20)))))}
            runCurrent();advanceTimeBy(500);job.cancelAndJoin()
            coVerify(exactly=1){android.endTouchPlaybackSession()}
            coVerify(exactly=0){android.dispatchGesture(any())}
        } finally {Dispatchers.resetMain()}
    }
}
