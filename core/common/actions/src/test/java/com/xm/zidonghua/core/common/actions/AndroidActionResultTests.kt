package com.xm.zidonghua.core.common.actions

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlinx.coroutines.launch

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class AndroidActionResultTests {
    @Test fun `recorded touch validation and replay planning never read points on main`() = kotlinx.coroutines.test.runTest {
        val source = listOf(
            com.xm.zidonghua.core.base.gesture.TouchPoint(0, 100f, 200f),
            com.xm.zidonghua.core.base.gesture.TouchPoint(10, 110f, 210f))
        val guarded = object : AbstractList<com.xm.zidonghua.core.base.gesture.TouchPoint>() {
            override val size get() = source.size
            override fun get(index: Int): com.xm.zidonghua.core.base.gesture.TouchPoint {
                assertNotSame(android.os.Looper.getMainLooper().thread, Thread.currentThread())
                return source[index]
            }
        }
        val gestures = mockk<com.xm.zidonghua.core.common.actions.gesture.GestureExecutor>()
        coEvery { gestures.dispatchGesture(any(), any()) } returns false
        val worker = AndroidActionExecutorImpl(gestures, mockk(relaxed = true), mockk(relaxed = true),
            androidx.test.core.app.ApplicationProvider.getApplicationContext())
        worker.init(service)
        assertFalse(worker.dispatchTouchGesture(com.xm.zidonghua.core.base.gesture.TouchGesture(
            listOf(com.xm.zidonghua.core.base.gesture.TouchStroke(0, guarded)))))
        coVerify(exactly = 1) { gestures.dispatchGesture(service, any()) }
    }

    private val service = mockk<AccessibilityService>(relaxed = true)
    private val executor = AndroidActionExecutorImpl(mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), androidx.test.core.app.ApplicationProvider.getApplicationContext())
    @Test fun `navigation window queries never run on the menu main thread`() = kotlinx.coroutines.test.runTest {
        executor.init(service)
        val queried = kotlinx.coroutines.CompletableDeferred<Unit>()
        every { service.windows } answers {
            assertNotSame(android.os.Looper.getMainLooper().thread, Thread.currentThread())
            queried.complete(Unit)
            emptyList()
        }
        val job = launch { executor.awaitSystemNavigation() }
        queried.await()
        job.cancel()
        job.join()
        verify(atLeast = 1) { service.windows }
    }
    @Test fun `an unbound service rejects debug requests`() {
        assertFalse(executor.performGlobalActionWithResult(AccessibilityService.GLOBAL_ACTION_HOME))
        assertFalse(executor.startActivityWithResult(Intent()))
        assertFalse(executor.sendBroadcastWithResult(Intent()))
        assertFalse(executor.writeTextOnFocusedItemWithResult("Hello", false))
    }
    @Test fun `system navigation preserves the Android acceptance result`() {
        executor.init(service)
        every { service.performGlobalAction(any()) } returns false
        assertFalse(executor.performGlobalActionWithResult(AccessibilityService.GLOBAL_ACTION_HOME))
        every { service.performGlobalAction(any()) } returns true
        assertTrue(executor.performGlobalActionWithResult(AccessibilityService.GLOBAL_ACTION_HOME))
    }
    @Test fun `a missing activity returns failure instead of completing the debug step`() {
        executor.init(service)
        every { service.startActivity(any()) } throws ActivityNotFoundException()
        assertFalse(executor.startActivityWithResult(Intent("test.NOT_FOUND")))
    }
    @Test fun `broadcast permission rejection returns failure`() {
        executor.init(service)
        every { service.sendBroadcast(any()) } throws SecurityException()
        assertFalse(executor.sendBroadcastWithResult(Intent("test.REJECTED")))
    }
    @Test fun `normal execution and debugging preserve the exact configured launcher request`() {
        executor.init(service)
        val intent = Intent.makeMainActivity(android.content.ComponentName("test.launcher", "test.launcher.Entry"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        executor.startActivity(intent)
        assertTrue(executor.startActivityWithResult(intent))
        val requests = mutableListOf<Intent>()
        verify(exactly = 2) { service.startActivity(capture(requests)) }
        requests.forEach { actual ->
            assertTrue(intent.filterEquals(actual))
            assertEquals(intent.flags, actual.flags)
        }
    }
    @Test fun `a denied launch is reported without crashing ordinary execution`() {
        executor.init(service)
        every { service.startActivity(any()) } throws SecurityException("private target data")
        executor.startActivity(Intent("test.DENIED"))
        assertFalse(executor.startActivityWithResult(Intent("test.DENIED")))
    }

    @Test fun `activity launch from the service adds its required task flag without mutating the configured intent`() {
        executor.init(service)
        val configured = Intent.makeMainActivity(android.content.ComponentName("test.launcher", "test.launcher.Entry"))
            .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("test.extra", "retained")
        assertTrue(executor.startActivityWithResult(configured))
        val actual = slot<Intent>()
        verify(exactly = 1) { service.startActivity(capture(actual)) }
        assertTrue(actual.captured.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(actual.captured.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertTrue(configured.filterEquals(actual.captured))
        assertEquals("retained", actual.captured.getStringExtra("test.extra"))
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP, configured.flags)
    }

    @Test fun `zero flags are launchable in normal execution and step debugging`() {
        executor.init(service)
        val configured = Intent.makeMainActivity(android.content.ComponentName("test.launcher", "test.launcher.Entry"))
            .setFlags(0)
        executor.startActivity(configured)
        assertTrue(executor.startActivityWithResult(configured))
        val requests = mutableListOf<Intent>()
        verify(exactly = 2) { service.startActivity(capture(requests)) }
        requests.forEach { actual ->
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, actual.flags)
            assertTrue(configured.filterEquals(actual))
        }
        assertEquals(0, configured.flags)
    }
}
