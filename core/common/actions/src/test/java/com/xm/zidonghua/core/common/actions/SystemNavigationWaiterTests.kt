package com.xm.zidonghua.core.common.actions

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SystemNavigationWaiterTests {
    private fun window(id: Int) = listOf(NavigationWindow(id, true, true, 0, 0, 1080, 1920))

    @Test fun `an unchanged window still waits for navigation animation`() = runTest {
        val waiter = SystemNavigationWaiter({ testScheduler.currentTime }, { window(1) })
        assertEquals(NavigationWaitResult.STABLE, waiter.await())
        assertEquals(600L, testScheduler.currentTime)
    }

    @Test fun `late changing windows extend the quiet period`() = runTest {
        val waiter = SystemNavigationWaiter({ testScheduler.currentTime }, {
            window(if (testScheduler.currentTime < 550) 1 else 2)
        })
        assertEquals(NavigationWaitResult.STABLE, waiter.await())
        assertEquals(800L, testScheduler.currentTime)
    }

    @Test fun `unreadable windows use a bounded fallback without claiming stability`() = runTest {
        val waiter = SystemNavigationWaiter({ testScheduler.currentTime }, { null })
        assertEquals(NavigationWaitResult.UNAVAILABLE, waiter.await())
        assertEquals(800L, testScheduler.currentTime)
    }

    @Test fun `continuously changing or missing windows cannot wait forever`() = runTest {
        var id = 0
        val waiter = SystemNavigationWaiter({ testScheduler.currentTime }, { window(id++) })
        assertEquals(NavigationWaitResult.TIMEOUT, waiter.await())
        assertEquals(2500L, testScheduler.currentTime)
    }

    @Test fun `stopping navigation cancels the wait before another input`() = runTest {
        var continued = false
        val job = launch {
            SystemNavigationWaiter({ testScheduler.currentTime }, { window(1) }).await()
            continued = true
        }
        advanceTimeBy(100); job.cancelAndJoin(); advanceUntilIdle()
        assertFalse(continued)
        assertEquals(100L, testScheduler.currentTime)
    }
}
