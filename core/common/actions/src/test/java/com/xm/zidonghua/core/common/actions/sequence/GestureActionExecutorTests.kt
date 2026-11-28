package com.xm.zidonghua.core.common.actions.sequence

import android.accessibilityservice.GestureDescription
import android.app.Application
import android.graphics.Point
import android.graphics.Path
import android.graphics.PathMeasure
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.common.actions.sequence.GestureAction
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GestureActionExecutorTests {
    private val android=mockk<AndroidActionExecutor>(relaxed=true)
    private val id=Identifier(databaseId=1)
    @After fun cleanup() = Dispatchers.resetMain()
    @Test fun `disabled randomization keeps click coordinates and duration exact`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val gesture=slot<GestureDescription>()
        coEvery { android.dispatchGesture(capture(gesture)) } just Runs
        val executor=GestureActionExecutor(android)
        repeat(12) {
            executor.execute(GestureAction.Click(id,id,"exact",repeatCount=1,isRepeatInfinite=false,repeatDelayMs=0,position=Point(145,289),pressDurationMs=500),false)
            assertEquals(500L,gesture.captured.getStroke(0).duration)
            val position=FloatArray(2)
            // A tap has zero path length. Add a segment to a copy to inspect its start point.
            val measurable = Path(gesture.captured.getStroke(0).path).apply { lineTo(146f,290f) }
            assertTrue(PathMeasure(measurable,false).getPosTan(0f,position,null))
            assertArrayEquals(floatArrayOf(145f,289f),position,0f)
        }
    }
    @Test fun `disabled randomization keeps swipe endpoints exact`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val gesture=slot<GestureDescription>(); coEvery { android.dispatchGesture(capture(gesture)) } just Runs
        GestureActionExecutor(android).execute(GestureAction.Swipe(id,id,"swipe",repeatCount=1,isRepeatInfinite=false,repeatDelayMs=0,fromPosition=Point(100,200),toPosition=Point(700,800),swipeDurationMs=450),false)
        assertEquals(450L,gesture.captured.getStroke(0).duration)
        val path=PathMeasure(gesture.captured.getStroke(0).path,false)
        val coordinates=FloatArray(2)
        path.getPosTan(0f,coordinates,null); assertArrayEquals(floatArrayOf(100f,200f),coordinates,0f)
        path.getPosTan(path.length,coordinates,null); assertArrayEquals(floatArrayOf(700f,800f),coordinates,0.001f)
    }
    @Test fun `disabled randomization keeps pause duration exact`() = runTest {
        GestureActionExecutor(android).execute(GestureAction.Pause(id,id,"pause",pauseDurationMs=731),false)
        assertEquals(731L,testScheduler.currentTime)
    }
    @Test fun `checked gesture failure stops repetitions`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        coEvery { android.dispatchGestureWithResult(any()) } returns false
        try {
            GestureActionExecutor(android).execute(GestureAction.Click(id,id,"failure",repeatCount=5,isRepeatInfinite=false,repeatDelayMs=0,position=Point(100,200),pressDurationMs=1),false,true)
            fail("Expected explicit injection failure")
        } catch (expected: IllegalStateException) { }
        coVerify(exactly=1) { android.dispatchGestureWithResult(any()) }
    }
}
