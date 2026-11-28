package com.xm.zidonghua.core.common.actions.sequence

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RepeatCancellationTests {
    @Test fun `infinite repeat observes cancellation even when an action completes synchronously`()=runTest {
        val source=object:Repeatable { override val repeatCount=1;override val isRepeatInfinite=true }
        var count=0
        val job=launch { source.repeat { if (++count==10) currentCoroutineContext().cancel() } }
        runCurrent()
        assertTrue(job.isCancelled)
        assertEquals(10,count)
    }
    @Test fun `finite zero delay repeat stops at cancellation rather than consuming its full count`()=runTest {
        val source=object:Repeatable { override val repeatCount=99999;override val isRepeatInfinite=false }
        var count=0
        val job=launch { source.repeat { if (++count==10) currentCoroutineContext().cancel() } }
        runCurrent()
        assertTrue(job.isCancelled)
        assertEquals(10,count)
    }
}
