package com.xm.zidonghua.core.common.actions.gesture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.*
import kotlinx.coroutines.test.*
import kotlinx.coroutines.async
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class GestureExecutorTests {
    @Test fun `Android sampling and dispatch leave the menu main thread`() = runTest {
        val service = mockk<AccessibilityService>()
        val gesture = mockk<GestureDescription>(relaxed = true)
        every { service.dispatchGesture(gesture, any(), any()) } answers {
            assertNotSame(android.os.Looper.getMainLooper().thread, Thread.currentThread())
            assertNull(thirdArg<android.os.Handler?>())
            secondArg<AccessibilityService.GestureResultCallback>().onCompleted(gesture)
            true
        }
        assertTrue(GestureExecutor(kotlinx.coroutines.Dispatchers.Default).dispatchGesture(service, gesture))
        verify(exactly = 1) { service.dispatchGesture(gesture, any(), any()) }
    }

    @Test fun `rejected gesture returns immediately without awaiting a callback that will never come`() = runTest {
        val service=mockk<AccessibilityService>()
        val gesture=mockk<GestureDescription>(relaxed=true)
        every { service.dispatchGesture(gesture,any(),any()) } returns false
        assertFalse(GestureExecutor(StandardTestDispatcher(testScheduler)).dispatchGesture(service,gesture))
        assertEquals(0,testScheduler.currentTime)
    }
    @Test fun `accepted completed gesture returns success`() = runTest {
        val service=mockk<AccessibilityService>()
        val gesture=mockk<GestureDescription>(relaxed=true)
        every { service.dispatchGesture(gesture,any(),any()) } answers {
            secondArg<AccessibilityService.GestureResultCallback>().onCompleted(gesture); true
        }
        assertTrue(GestureExecutor(StandardTestDispatcher(testScheduler)).dispatchGesture(service,gesture))
    }
    @Test fun `accepted cancelled gesture returns failure`() = runTest {
        val service=mockk<AccessibilityService>()
        val gesture=mockk<GestureDescription>(relaxed=true)
        every { service.dispatchGesture(gesture,any(),any()) } answers {
            secondArg<AccessibilityService.GestureResultCallback>().onCancelled(gesture); true
        }
        assertFalse(GestureExecutor(StandardTestDispatcher(testScheduler)).dispatchGesture(service,gesture))
    }
    @Test fun `short recorded tap accepts a completion delayed by input dispatch and main thread scheduling`() = runTest {
        val service = mockk<AccessibilityService>()
        val stroke = mockk<GestureDescription.StrokeDescription>()
        val gesture = mockk<GestureDescription>()
        every { stroke.startTime } returns 0L
        every { stroke.duration } returns 69L
        every { gesture.strokeCount } returns 1
        every { gesture.getStroke(0) } returns stroke
        var callback: AccessibilityService.GestureResultCallback? = null
        every { service.dispatchGesture(gesture,any(),any()) } answers { callback=secondArg();true }
        val result = async { GestureExecutor(StandardTestDispatcher(testScheduler)).dispatchGesture(service,gesture) }
        runCurrent();advanceTimeBy(300)
        assertFalse(result.isCompleted)
        callback!!.onCompleted(gesture);runCurrent()
        assertTrue(result.await())
        assertEquals(300L,testScheduler.currentTime)
    }
    @Test fun `accepted short gesture without any callback still times out`() = runTest {
        val service = mockk<AccessibilityService>()
        val gesture = mockk<GestureDescription>(relaxed=true)
        every { service.dispatchGesture(gesture,any(),any()) } returns true
        val result = async { GestureExecutor(StandardTestDispatcher(testScheduler)).dispatchGesture(service,gesture) }
        advanceUntilIdle()
        assertFalse(result.await())
        assertEquals(2_000L,testScheduler.currentTime)
    }
}
