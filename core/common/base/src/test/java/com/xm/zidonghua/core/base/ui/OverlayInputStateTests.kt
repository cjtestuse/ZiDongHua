package com.xm.zidonghua.core.base.ui

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverlayInputStateTests {
    // MockK must construct a valid native region for argument matching and diagnostic rendering.
    @Before fun nativeRegionArguments() { registerInstanceFactory { Region() } }
    private fun connection(windows: List<AccessibilityWindowInfo>) = mockk<AccessibilityService>(relaxed = true) {
        every { serviceInfo } returns AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_VIEW_CLICKED
        }
        every { this@mockk.windows } returns windows
    }
    private fun window(number: Int = 17, bounds: () -> Rect) = mockk<AccessibilityWindowInfo>(relaxed = true) {
        every { id } returns number
        if (Build.VERSION.SDK_INT >= 33) every { getRegionInScreen(any()) } answers { firstArg<Region>().set(bounds()); Unit }
        every { getBoundsInScreen(any()) } answers { firstArg<Rect>().set(bounds()); Unit }
    }

    @Test fun `execution waits for the actual OS input region and does not poll an idle system`() = runTest {
        var bounds = Rect(0, 100, 48, 400)
        val service = connection(listOf(window { bounds }))
        val observer = OverlayInputState(StandardTestDispatcher(testScheduler)); observer.attach(service)
        var ready = false
        val work = launch { ready = observer.awaitRegion(17, Region(0,100,48,196)) }
        runCurrent(); assertFalse(work.isCompleted)
        advanceTimeBy(500); runCurrent()
        verify(exactly = 1) { service.windows }
        bounds = Rect(0,100,48,196); observer.onWindowsChanged(); runCurrent()
        assertTrue(work.isCompleted); assertTrue(ready)
        verify(exactly = 2) { service.windows }
        if (Build.VERSION.SDK_INT >= 33) verify(exactly = 2) { service.clearCache() }
        assertTrue(service.serviceInfo.eventTypes and AccessibilityEvent.TYPE_WINDOWS_CHANGED != 0)
        assertTrue(service.serviceInfo.eventTypes and AccessibilityEvent.TYPE_VIEW_CLICKED != 0)
    }

    @Test fun `unrelated window changes never authorize an incorrect input region`() = runTest {
        val service = connection(listOf(window { Rect(0,100,48,400) }))
        val observer = OverlayInputState(StandardTestDispatcher(testScheduler)); observer.attach(service)
        var ready = true
        val work = launch { ready = observer.awaitRegion(17, Region(0,100,48,196)) }
        runCurrent(); observer.onWindowsChanged(); runCurrent()
        assertFalse(work.isCompleted)
        advanceTimeBy(2_000); runCurrent()
        assertTrue(work.isCompleted); assertFalse(ready)
    }

    @Test fun `a detached service cannot release an old presentation wait`() = runTest {
        val service = connection(listOf(window { Rect(0,100,48,400) }))
        val observer = OverlayInputState(StandardTestDispatcher(testScheduler)); observer.attach(service)
        var ready = true
        val work = launch { ready = observer.awaitRegion(17, Region(0,100,48,196)) }
        runCurrent(); observer.detach(service); runCurrent()
        assertTrue(work.isCompleted); assertFalse(ready)
    }
    @Test @Config(sdk = [33])
    fun `a cached matching region cannot authorize a stale transition`() = runTest {
        var cached = Rect(0,100,48,196)
        val service = connection(listOf(window { cached }))
        every { service.clearCache() } answers { cached = Rect(0,100,48,400); true }
        val observer = OverlayInputState(StandardTestDispatcher(testScheduler)); observer.attach(service)
        var ready = true
        val work = launch { ready = observer.awaitRegion(17, Region(0,100,48,196)) }
        runCurrent(); assertFalse(work.isCompleted)
        advanceTimeBy(2_000); runCurrent()
        assertTrue(work.isCompleted); assertFalse(ready)
    }

    @Test fun `legacy windows must also surrender the inactive menus input region`() = runTest {
        var hidden = Rect(0,100,48,400)
        val service = connection(listOf(window { Rect(0,100,48,196) }, window(18) { hidden }))
        val observer = OverlayInputState(StandardTestDispatcher(testScheduler)); observer.attach(service)
        var ready = false
        val work = launch { ready = observer.awaitRegion(17, Region(0,100,48,196), 18) }
        runCurrent(); assertFalse(work.isCompleted)
        hidden = Rect(); observer.onWindowsChanged(); runCurrent()
        assertTrue(work.isCompleted); assertTrue(ready)
    }

    @Test fun `disconnecting during an OS query cannot acknowledge the old service`() = runTest {
        val service = connection(emptyList())
        val observer = OverlayInputState(StandardTestDispatcher(testScheduler)); observer.attach(service)
        every { service.windows } answers { observer.detach(service); listOf(window { Rect(0,100,48,196) }) }
        var ready = true
        val work = launch { ready = observer.awaitRegion(17, Region(0,100,48,196)) }
        runCurrent(); assertTrue(work.isCompleted); assertFalse(ready)
    }

    @Test fun `a rejected system query times out without authorizing execution`() = runTest {
        val service = connection(emptyList())
        every { service.windows } throws IllegalStateException()
        val observer = OverlayInputState(StandardTestDispatcher(testScheduler)); observer.attach(service)
        var ready = true
        val work = launch { ready = observer.awaitRegion(17, Region(0,100,48,196)) }
        runCurrent(); advanceTimeBy(2_000); runCurrent()
        assertTrue(work.isCompleted); assertFalse(ready)
    }

}
