package com.xm.zidonghua.core.common.actions

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.diagnostics.*
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class ActivityLaunchDiagnosticsTests {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val service = mockk<AccessibilityService>(relaxed = true)
    private val root = mockk<AccessibilityNodeInfo>(relaxed = true)
    private val window = mockk<AccessibilityWindowInfo>(relaxed = true)
    private val records = java.util.Collections.synchronizedList(mutableListOf<Pair<DiagnosticEvent, Map<DiagnosticMetric, Long>>>())
    private val configured = Intent.makeMainActivity(ComponentName("private.target", "private.target.Entry"))
        .setFlags(0).putExtra("private.key", "private.value")
    private val request = ActivityLaunchRequest(trace = 100, run = 200, rule = 3, action = 5, mode = 1, advanced = false)
    private lateinit var tracker: ActivityLaunchDiagnostics

    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        mockkObject(DiagnosticLog)
        every { DiagnosticLog.record(any(), any(), any()) } answers {
            records += firstArg<DiagnosticEvent>() to secondArg<Map<DiagnosticMetric, Long>>()
        }
        every { window.type } returns AccessibilityWindowInfo.TYPE_APPLICATION
        every { window.isActive } returns true
        every { window.root } returns root
        every { root.packageName } returns "private.target"
        every { service.windows } returns listOf(window)
        tracker = ActivityLaunchDiagnostics(context, StandardTestDispatcher()) { service }
    }

    @After fun cleanup() { tracker.reset(); Dispatchers.resetMain(); unmockkAll() }

    private fun finished() = records.filter { it.first == DiagnosticEvent.LAUNCH_FINISHED }.map { it.second }

    @Test fun `automation prepares and observes launch off main while preserving the main thread launcher route`() = runTest {
        tracker = ActivityLaunchDiagnostics(context, Dispatchers.IO) { service }
        every { service.windows } answers {
            assertNotSame(android.os.Looper.getMainLooper().thread, Thread.currentThread())
            listOf(window)
        }
        every { service.startActivity(any()) } answers {
            assertSame(android.os.Looper.getMainLooper().thread, Thread.currentThread())
        }
        assertTrue(tracker.startPrepared(configured, request).accepted)
        assertEquals(ActivityLaunchStatus.TARGET_VISIBLE, tracker.awaitResult(request.trace)!!.status)
        verify(exactly = 1) { service.startActivity(any()) }
        assertEquals(0, configured.flags)
    }

    @Test fun `a slow diagnostic query leaves main responsive and cancellation prevents a late app launch`() = runTest {
        tracker = ActivityLaunchDiagnostics(context, Dispatchers.IO) { service }
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        every { service.windows } answers {
            assertNotSame(android.os.Looper.getMainLooper().thread, Thread.currentThread())
            entered.countDown()
            check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
            listOf(window)
        }
        val action = launch { tracker.startPrepared(configured, request) }
        try {
            assertTrue(kotlinx.coroutines.withContext(Dispatchers.IO) { entered.await(5, java.util.concurrent.TimeUnit.SECONDS) })
            var responsive = false
            launch(Dispatchers.Main) { responsive = true }
            runCurrent()
            assertTrue(responsive)
            action.cancel()
        } finally { release.countDown(); action.join() }
        assertEquals(ActivityLaunchStatus.CANCELLED, tracker.result(request.trace)!!.status)
        verify(exactly = 0) { service.startActivity(any()) }
    }

    @Test fun `the action awaits a delayed target instead of ending its observation after one second`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { root.packageName } returns "private.other"
        tracker.start(configured, request)
        var observed: ActivityLaunchResult? = null
        val action = launch { observed = tracker.awaitResult(request.trace) }
        advanceTimeBy(1001); runCurrent(); assertFalse(action.isCompleted)
        every { root.packageName } returns "private.target"
        advanceUntilIdle(); action.join()
        assertEquals(ActivityLaunchStatus.TARGET_VISIBLE, observed!!.status)
        assertEquals(1500L, testScheduler.currentTime)
        verify(exactly = 1) { service.startActivity(any()) }
    }

    @Test fun `stopping an awaiting action also releases its observation job`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { root.packageName } returns "private.other"
        tracker.start(configured, request)
        val action = launch { tracker.awaitResult(request.trace) }
        advanceTimeBy(200); action.cancelAndJoin(); advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.CANCELLED, tracker.result(request.trace)!!.status)
        assertEquals(200L, testScheduler.currentTime)
    }

    @Test fun `an accepted call requires an active target window before reporting visible`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        assertEquals(ActivityLaunchStatus.PENDING, tracker.start(configured, request).status)
        runCurrent()
        assertEquals(ActivityLaunchStatus.TARGET_VISIBLE, tracker.result(100)!!.status)
        assertEquals(1, finished().size)
        val metrics = records.first { it.first == DiagnosticEvent.ACTIVITY_START_REQUESTED }.second
        assertEquals(100L, metrics[DiagnosticMetric.TRACE]); assertEquals(200L, metrics[DiagnosticMetric.RUN])
        assertEquals(3L, metrics[DiagnosticMetric.RULE]); assertEquals(5L, metrics[DiagnosticMetric.ACTION])
        assertEquals(0L, metrics[DiagnosticMetric.CONFIG_FLAGS])
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK.toLong(), metrics[DiagnosticMetric.FLAGS])
        assertEquals(1L, metrics[DiagnosticMetric.EXTRA_COUNT])
        assertTrue(metrics.getValue(DiagnosticMetric.TARGET_TOKEN) > 0)
        assertFalse(records.toString().contains("private."))
        verify(exactly = 0) { root.text }; verify(exactly = 0) { root.getChild(any()) }
        verify(exactly = 2) { root.recycle() }; verify(exactly = 2) { window.recycle() }
        advanceTimeBy(3_600_000); runCurrent()
        verify(exactly = 2) { service.windows }
    }

    @Test fun `a silent return with another foreground app is unconfirmed rather than a false success or invented OS rejection`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { root.packageName } returns "private.other"
        assertTrue(tracker.start(configured, request).accepted)
        advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.OTHER_WINDOW, tracker.result(100)!!.status)
        assertEquals(ActivityLaunchFailure.NONE, tracker.result(100)!!.failure)
        assertEquals(1, finished().size)
        assertEquals(2L, finished().single()[DiagnosticMetric.OBSERVATION])
        verify(exactly = 10) { service.windows }
        val samples = records.count { it.first == DiagnosticEvent.LAUNCH_WINDOW_SAMPLE }
        assertEquals(1, samples) // Unchanged samples do not fill the log.
        advanceTimeBy(3_600_000); runCurrent()
        verify(exactly = 10) { service.windows }
    }

    @Test fun `a login handoff changes the window without falsely claiming the selected package is visible`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { root.packageName } returns "private.other"
        every { window.id } returns 10
        tracker.start(configured, request)
        every { window.id } returns 20
        advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.WINDOW_CHANGED, tracker.result(request.trace)!!.status)
        assertEquals(8L, finished().single()[DiagnosticMetric.OBSERVATION])
        assertEquals(1L, finished().single()[DiagnosticMetric.FLAGS])
        assertEquals(500L, testScheduler.currentTime)
        assertFalse(records.toString().contains("private."))
    }

    @Test fun `a cold application appearing after five seconds is still observed`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { root.packageName } answers { if (testScheduler.currentTime < 5500) "private.other" else "private.target" }
        tracker.start(configured, request)
        advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.TARGET_VISIBLE, tracker.result(request.trace)!!.status)
        assertEquals(7000L, testScheduler.currentTime)
    }

    @Test fun `a target becoming visible later is confirmed without changing or relaunching it`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { root.packageName } returns context.packageName
        tracker.start(configured, request); runCurrent(); advanceTimeBy(2000); runCurrent()
        every { root.packageName } returns "private.target"
        advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.TARGET_VISIBLE, tracker.result(100)!!.status)
        verify(exactly = 1) { service.startActivity(any()) }
        assertEquals(listOf(2L, 1L), records.filter { it.first == DiagnosticEvent.LAUNCH_WINDOW_SAMPLE }
            .map { it.second[DiagnosticMetric.OBSERVATION] })
    }

    @Test fun `a missing service rejects with a fixed reason and no dispatch`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        tracker = ActivityLaunchDiagnostics(context, StandardTestDispatcher()) { null }
        val result = tracker.start(configured, request)
        assertFalse(result.accepted); assertEquals(ActivityLaunchFailure.SERVICE_UNAVAILABLE, result.failure)
        assertEquals(1L, finished().single()[DiagnosticMetric.REASON])
        verify(exactly = 0) { service.startActivity(any()) }
    }

    @Test fun `Android rejections preserve specific failure classes and the same trace`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val cases = listOf(ActivityNotFoundException("private.value") to ActivityLaunchFailure.ACTIVITY_NOT_FOUND,
            SecurityException("private.value") to ActivityLaunchFailure.SECURITY_DENIED,
            IllegalArgumentException("private.value") to ActivityLaunchFailure.INVALID_ARGUMENT,
            android.util.AndroidRuntimeException("private.value") to ActivityLaunchFailure.ANDROID_RUNTIME)
        for ((exception, expected) in cases) {
            every { service.startActivity(any()) } throws exception
            val result = tracker.start(configured, request)
            assertFalse(result.accepted); assertEquals(expected, result.failure)
            assertEquals(100, result.trace)
            assertEquals(expected.code, finished().last()[DiagnosticMetric.REASON])
        }
        assertFalse(records.toString().contains("private."))
        verify(exactly = cases.size) { service.windows } // One baseline per call; no observer after rejection.
    }

    @Test fun `inaccessible roots or window errors are unavailable rather than reported as successful or blocked`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { window.root } returns null
        tracker.start(configured, request); advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.WINDOW_UNAVAILABLE, tracker.result(100)!!.status)
        every { service.windows } throws SecurityException("private.window")
        tracker.start(configured, request.copy(trace = 101)); advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.WINDOW_UNAVAILABLE, tracker.result(101)!!.status)
    }

    @Test fun `an inactive target window cannot confirm a launch`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { window.isActive } returns false
        every { window.isFocused } returns false
        tracker.start(configured, request); advanceUntilIdle()
        assertEquals(ActivityLaunchStatus.WINDOW_UNAVAILABLE, tracker.result(100)!!.status)
        verify(exactly = 0) { window.root }
    }

    @Test fun `new launches and service reset terminate previous observation once and release its jobs`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        every { root.packageName } returns context.packageName
        tracker.start(configured, request); runCurrent()
        tracker.start(configured, request.copy(trace = 101)); runCurrent()
        tracker.reset(); tracker.reset(); advanceUntilIdle()
        assertEquals(listOf(5L, 6L), finished().map { it[DiagnosticMetric.OBSERVATION] })
        assertNull(tracker.result(101)); assertEquals(2, finished().size)
        verify(exactly = 4) { service.windows }
    }

    @Test fun `target aliases correlate only within this tracker and never persist a reusable identity`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        fun latestToken() = records.last { it.first == DiagnosticEvent.ACTIVITY_START_REQUESTED }.second[DiagnosticMetric.TARGET_TOKEN]
        tracker.start(configured, request); val first = latestToken()
        tracker.start(configured, request.copy(trace = 101)); assertEquals(first, latestToken())
        tracker.reset()
        tracker = ActivityLaunchDiagnostics(context, StandardTestDispatcher()) { service }
        tracker.start(configured, request); assertNotEquals(first, latestToken())
        tracker.reset()
        assertFalse(records.toString().contains("private."))
    }

    @Test fun `optional package queries failing never mislabel a found entry or prevent its launch`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val pm = mockk<android.content.pm.PackageManager>()
        val info = android.content.pm.ActivityInfo().apply {
            packageName = "private.target"; name = "private.target.Entry"; enabled = true; exported = true
            applicationInfo = android.content.pm.ApplicationInfo().apply { enabled = true; uid = 9876 }
        }
        every { pm.getActivityInfo(any<ComponentName>(), any<Int>()) } returns info
        every { pm.queryIntentActivities(any(), any<Int>()) } throws SecurityException("private.query")
        every { pm.getPackageInfo(any<String>(), any<Int>()) } throws android.content.pm.PackageManager.NameNotFoundException("private.target")
        val wrapper = object : android.content.ContextWrapper(context) {
            override fun getPackageManager() = pm
        }
        tracker = ActivityLaunchDiagnostics(wrapper, StandardTestDispatcher()) { service }
        assertTrue(tracker.start(configured, request).accepted)
        runCurrent()
        val metrics = records.single { it.first == DiagnosticEvent.LAUNCH_PREFLIGHT }.second
        assertEquals(1L, metrics[DiagnosticMetric.LOOKUP])
        assertEquals(-1L, metrics[DiagnosticMetric.TARGET_VERSION])
        verify(exactly = 1) { service.startActivity(any()) }
    }
}
