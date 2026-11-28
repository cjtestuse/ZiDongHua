package com.xm.zidonghua.diagnostics

import android.app.Activity
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.diagnostics.*
import io.mockk.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class DiagnosticHealthMonitorTests {
    private var monitor: DiagnosticHealthMonitor? = null
    @After fun cleanup() { monitor?.stop(); unmockkAll() }

    @Test fun `a main thread stall is recorded once and a recovery is distinct from an OS ANR`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        mockkObject(DiagnosticLog)
        every { DiagnosticLog.record(any(), any(), any()) } answers { events += firstArg<DiagnosticEvent>() }
        val posts = mutableListOf<() -> Unit>()
        val instance = DiagnosticHealthMonitor(ApplicationProvider.getApplicationContext(), StandardTestDispatcher(testScheduler),
            { testScheduler.currentTime }, { posts += it }, { 0 }).also { monitor = it }
        val activity = mockk<Activity>(relaxed = true)
        instance.onActivityResumed(activity); runCurrent()
        advanceTimeBy(20_001); runCurrent()
        assertEquals(1, events.count { it == DiagnosticEvent.MAIN_THREAD_STALLED })
        assertEquals(1, posts.size) // No expanding queue of main-thread probes.
        posts.single().invoke(); advanceTimeBy(5_000); runCurrent()
        assertEquals(1, events.count { it == DiagnosticEvent.MAIN_THREAD_RECOVERED })
        instance.onActivityPaused(activity); advanceTimeBy(5_000); runCurrent()
        val count = posts.size
        advanceTimeBy(3_600_000); runCurrent()
        assertEquals(count, posts.size)
        assertEquals(1, events.count { it == DiagnosticEvent.HEALTH_SAMPLE })
    }

    @Test fun `healthy monitoring samples at most once a minute and stops when background work ends`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        mockkObject(DiagnosticLog)
        every { DiagnosticLog.record(any(), any(), any()) } answers { events += firstArg<DiagnosticEvent>() }
        val instance = DiagnosticHealthMonitor(ApplicationProvider.getApplicationContext(), StandardTestDispatcher(testScheduler),
            { testScheduler.currentTime }, { it() }, { 0 }).also { monitor = it }
        val activity = mockk<Activity>(relaxed = true)
        instance.onActivityResumed(activity); runCurrent()
        advanceTimeBy(60_001); runCurrent()
        assertEquals(2, events.count { it == DiagnosticEvent.HEALTH_SAMPLE })
        assertFalse(events.contains(DiagnosticEvent.MAIN_THREAD_STALLED))
        instance.onActivityPaused(activity); advanceTimeBy(5_000); runCurrent()
        advanceTimeBy(3_600_000); runCurrent()
        assertEquals(2, events.count { it == DiagnosticEvent.HEALTH_SAMPLE })
    }

    @Test fun `brief foreground sessions share the same minute limit rather than resampling on every resume`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        mockkObject(DiagnosticLog)
        every { DiagnosticLog.record(any(), any(), any()) } answers { events += firstArg<DiagnosticEvent>() }
        val instance = DiagnosticHealthMonitor(ApplicationProvider.getApplicationContext(), StandardTestDispatcher(testScheduler),
            { testScheduler.currentTime }, { it() }, { 0 }).also { monitor = it }
        val activity = mockk<Activity>(relaxed = true)
        repeat(5) {
            instance.onActivityResumed(activity); runCurrent()
            instance.onActivityPaused(activity); advanceTimeBy(5_001); runCurrent()
        }
        assertEquals(1, events.count { it == DiagnosticEvent.HEALTH_SAMPLE })
        advanceTimeBy(60_000)
        instance.onActivityResumed(activity); runCurrent()
        assertEquals(2, events.count { it == DiagnosticEvent.HEALTH_SAMPLE })
        instance.onActivityPaused(activity); advanceTimeBy(5_001); runCurrent()
    }
}
