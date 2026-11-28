package com.xm.zidonghua.core.common.overlays.menu

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [24, 29, 33])
class MenuFrameCommitTests {
    @After fun restoreMain() { Dispatchers.resetMain() }
    private fun window() = object : View(ApplicationProvider.getApplicationContext<Context>()) {
        override fun isAttachedToWindow() = true
        override fun isHardwareAccelerated() = false
        override fun postOnAnimation(action: Runnable) { Handler(Looper.getMainLooper()).postDelayed(action, 16) }
    }

    private class AttachingWindow(context: Context) : View(context) {
        var attached = false
        val listeners = mutableListOf<OnAttachStateChangeListener>()
        override fun isAttachedToWindow() = attached
        override fun isHardwareAccelerated() = false
        override fun postOnAnimation(action: Runnable) { Handler(Looper.getMainLooper()).postDelayed(action, 16) }
        override fun addOnAttachStateChangeListener(listener: OnAttachStateChangeListener) { listeners += listener }
        override fun removeOnAttachStateChangeListener(listener: OnAttachStateChangeListener) { listeners -= listener }
        fun attach() { attached = true; listeners.toList().forEach { it.onViewAttachedToWindow(this) } }
    }

    @Test fun `initial window attachment precedes frame acknowledgement`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val view = AttachingWindow(ApplicationProvider.getApplicationContext())
        var ready = false
        val work = launch { ready = view.awaitMenuFrameCommit() }
        runCurrent(); assertFalse(work.isCompleted); assertEquals(1, view.listeners.size)
        view.attach(); runCurrent(); assertFalse(work.isCompleted); assertTrue(view.listeners.isEmpty())
        view.viewTreeObserver.dispatchOnPreDraw(); shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); runCurrent()
        assertTrue(work.isCompleted); assertTrue(ready)
    }

    @Test fun `closing before initial attachment removes its pending listener`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val view = AttachingWindow(ApplicationProvider.getApplicationContext()); var released = false
        val work = launch { view.awaitMenuFrameCommit(); released = true }
        runCurrent(); assertEquals(1, view.listeners.size)
        work.cancel(); runCurrent(); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(view.listeners.isEmpty()); view.attach(); runCurrent()
        assertTrue(work.isCancelled); assertFalse(released)
    }

    @Test fun `software presentation acknowledges a drawn frame rather than queue idleness`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val view = window(); var ready = false
        val work = launch { ready = view.awaitMenuFrameCommit() }
        runCurrent(); shadowOf(Looper.getMainLooper()).idle(); runCurrent()
        assertFalse(work.isCompleted)
        view.viewTreeObserver.dispatchOnPreDraw()
        shadowOf(Looper.getMainLooper()).idle(); runCurrent()
        assertFalse(work.isCompleted)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); runCurrent()
        assertTrue(work.isCompleted); assertTrue(ready)
    }

    @Test fun `closing a pending presentation cannot release late execution`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val view = window(); var released = false
        val work = launch { view.awaitMenuFrameCommit(); released = true }
        runCurrent(); work.cancel(); runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        view.viewTreeObserver.dispatchOnPreDraw()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32)); runCurrent()
        assertTrue(work.isCancelled); assertFalse(released)
    }

    @Test fun `missing presentation acknowledgement fails rather than authorizing execution`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var ready = true
        val work = launch { ready = window().awaitMenuFrameCommit() }
        runCurrent(); advanceTimeBy(2_000); runCurrent()
        assertTrue(work.isCompleted); assertFalse(ready)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun `an unattached window cannot acknowledge presentation`() = runTest {
        val view = View(ApplicationProvider.getApplicationContext<Context>())
        assertFalse(view.awaitMenuFrameCommit())
    }
}
