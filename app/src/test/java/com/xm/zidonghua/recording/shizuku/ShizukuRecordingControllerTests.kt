package com.xm.zidonghua.recording.shizuku

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import rikka.shizuku.Shizuku
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import com.xm.zidonghua.core.base.gesture.TouchGesture
import com.xm.zidonghua.core.base.gesture.TouchStroke
import com.xm.zidonghua.core.base.gesture.TouchPoint
import kotlin.coroutines.CoroutineContext
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ShizukuRecordingControllerTests {
    private lateinit var context: Context
    @Before fun setup() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        context = spyk(app)
        val manager = mockk<PackageManager>()
        every { context.packageManager } returns manager
        every { manager.getPackageInfo(ShizukuRecordingController.MANAGER_PACKAGE, 0) } returns android.content.pm.PackageInfo()
        app.getSharedPreferences("recording", 0).edit().clear().commit()
        mockkStatic(Shizuku::class)
        every { Shizuku.addBinderReceivedListenerSticky(any()) } answers {
            firstArg<Shizuku.OnBinderReceivedListener>().onBinderReceived()
        }
        every { Shizuku.addBinderDeadListener(any()) } just Runs
        every { Shizuku.addRequestPermissionResultListener(any()) } just Runs
        every { Shizuku.pingBinder() } returns true
        every { Shizuku.getUid() } returns 2000
        every { Shizuku.checkSelfPermission() } returns PackageManager.PERMISSION_DENIED
        every { Shizuku.requestPermission(any()) } just Runs
    }
    @After fun cleanup() { Dispatchers.resetMain(); unmockkAll() }

    private fun bindRemote(reason: RecordingInputFailure, supported: Boolean = false): IRecordingInputService {
        every { Shizuku.checkSelfPermission() } returns PackageManager.PERMISSION_GRANTED
        val remote = mockk<IRecordingInputService>()
        val binder = mockk<IBinder>()
        every { binder.queryLocalInterface(any()) } returns remote
        every { remote.uid } returns 2000
        every { remote.start(any(), any(), any(), any()) } returns supported
        every { remote.failureReason } returns reason.name
        every { remote.probeDetails } returns "worker64Bit=true"
        every { Shizuku.bindUserService(any(), any()) } answers {
            secondArg<ServiceConnection>().onServiceConnected(ComponentName(context.packageName, RecordingInputService::class.java.name), binder)
        }
        every { Shizuku.unbindUserService(any(), any(), true) } just Runs
        return remote
    }

    private fun startTest(controller: ShizukuRecordingController, owner: Any = Any()): Boolean =
        controller.startSelfTest(owner,1000,2000,0,{}, {}, {})

    private fun TestScope.waitForBackground(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            runCurrent()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue("Background operation did not complete", System.nanoTime() < deadline)
            Thread.sleep(5)
        }
        runCurrent()
    }

    private fun completedTest(): RecordingSelfTest {
        val test = RecordingSelfTest(SelfTestPoint(100f,200f),SelfTestPoint(100f,500f),SelfTestPoint(800f,500f),40f,12f)
        test.begin(1000)
        fun event(time: Long, action: Int, x: Float, y: Float) {
            val sample = SelfTestSample(time,action,SelfTestPoint(x,y));test.onLocal(sample);test.onRecorded(sample)
        }
        event(1100,0,100f,200f);event(1150,1,100f,200f)
        event(1300,0,100f,500f);event(1400,2,400f,500f);event(1500,1,800f,500f)
        finishMultiTest(test)
        assertEquals(SelfTestStage.PASSED,test.stage)
        return test
    }

    @Test fun `failed self-test setup preserves its cause across refresh and retry requires real gesture validation`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val remote = bindRemote(RecordingInputFailure.INPUT_PERMISSION)
        val controller = ShizukuRecordingController(context, dispatcher)
        startTest(controller)
        assertEquals(ShizukuRecordingStatus.CHECKING, controller.status.value)
        advanceUntilIdle()
        assertEquals(ShizukuRecordingStatus.INPUT_UNAVAILABLE, controller.status.value)
        assertEquals(RecordingInputFailure.INPUT_PERMISSION, controller.failure.value)
        assertFalse(controller.enabled.value)
        controller.refresh()
        assertEquals(ShizukuRecordingStatus.INPUT_UNAVAILABLE, controller.status.value)
        assertEquals(RecordingInputFailure.INPUT_PERMISSION, controller.failure.value)
        every { remote.start(any(), any(), any(), any()) } returns true
        startTest(controller)
        advanceUntilIdle()
        assertFalse(controller.enabled.value)
        assertNull(controller.failure.value)
        assertEquals(ShizukuRecordingStatus.AVAILABLE, controller.status.value)
        controller.releaseRecording(); advanceUntilIdle()
        verify(exactly = 2) { Shizuku.unbindUserService(any(), any(), true) }
    }

    @Test fun `native library failure is reported separately from denied input access`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        bindRemote(RecordingInputFailure.NATIVE_LIBRARY)
        val controller = ShizukuRecordingController(context, dispatcher)
        startTest(controller); advanceUntilIdle()
        assertEquals(RecordingInputFailure.NATIVE_LIBRARY, controller.failure.value)
        assertFalse(controller.enabled.value)
    }

    @Test fun `service bind timeout disables recording retains failure and releases the worker`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        every { Shizuku.checkSelfPermission() } returns PackageManager.PERMISSION_GRANTED
        every { Shizuku.bindUserService(any(), any()) } just Runs
        every { Shizuku.unbindUserService(any(), any(), true) } just Runs
        val controller = ShizukuRecordingController(context, dispatcher)
        startTest(controller); advanceUntilIdle()
        controller.refresh()
        assertEquals(ShizukuRecordingStatus.FAILED, controller.status.value)
        assertEquals(RecordingInputFailure.SERVICE_CONNECTION, controller.failure.value)
        assertFalse(controller.enabled.value)
        verify(exactly = 1) { Shizuku.unbindUserService(any(), any(), true) }
    }

    @Test fun `root user service is rejected even when Shizuku binder reports shell`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val remote = bindRemote(RecordingInputFailure.SERVICE_ERROR)
        every { remote.uid } returns 0
        val controller = ShizukuRecordingController(context, dispatcher)
        startTest(controller); advanceUntilIdle()
        assertEquals(ShizukuRecordingStatus.ADB_REQUIRED, controller.status.value)
        assertFalse(controller.enabled.value)
        verify(exactly = 0) { remote.start(any(), any(), any(), any()) }
    }

    @Test fun `immediate bind error invokes self-test failure callback without an observed checking state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        every { Shizuku.checkSelfPermission() } returns PackageManager.PERMISSION_GRANTED
        every { Shizuku.bindUserService(any(), any()) } throws IllegalStateException("worker unavailable")
        every { Shizuku.unbindUserService(any(), any(), true) } just Runs
        val controller = ShizukuRecordingController(context, dispatcher)
        var failed = false
        controller.startSelfTest(Any(),1000,2000,0,{}, {}, { failed = true }); advanceUntilIdle()
        assertTrue(failed)
        assertEquals(ShizukuRecordingStatus.FAILED, controller.status.value)
        assertFalse(controller.enabled.value)
    }

    @Test fun `root server never requests permission or starts privileged worker`() {
        every { Shizuku.getUid() } returns 0
        val controller = ShizukuRecordingController(context)
        controller.requestPermission()
        startTest(controller)
        assertEquals(ShizukuRecordingStatus.ADB_REQUIRED, controller.status.value)
        assertFalse(controller.enabled.value)
        verify(exactly = 0) { Shizuku.requestPermission(any()) }
        verify(exactly = 0) { Shizuku.bindUserService(any(), any()) }
    }

    @Test fun `only explicit user request opens authorization`() {
        val controller = ShizukuRecordingController(context)
        startTest(controller)
        assertFalse(controller.enabled.value)
        verify(exactly = 0) { Shizuku.requestPermission(any()) }
        controller.requestPermission()
        verify(exactly = 1) { Shizuku.requestPermission(any()) }
    }

    @Test fun `missing server does not bind or enable recording`() {
        every { Shizuku.pingBinder() } returns false
        val controller = ShizukuRecordingController(context)
        startTest(controller)
        assertEquals(ShizukuRecordingStatus.NOT_RUNNING, controller.status.value)
        assertFalse(controller.enabled.value)
        verify(exactly = 0) { Shizuku.bindUserService(any(), any()) }
    }

    @Test fun `binder attachment in progress does not erase an enabled preference`() {
        context.getSharedPreferences("recording", 0).edit().putBoolean("shizuku_adb_recording", true).commit()
        var received: Shizuku.OnBinderReceivedListener? = null
        every { Shizuku.addBinderReceivedListenerSticky(any()) } answers { received = firstArg() }
        val controller = ShizukuRecordingController(context)
        assertEquals(ShizukuRecordingStatus.NOT_RUNNING, controller.status.value)
        assertTrue(controller.enabled.value)
        verify(exactly = 0) { Shizuku.checkSelfPermission() }
        every { Shizuku.checkSelfPermission() } returns PackageManager.PERMISSION_GRANTED
        received!!.onBinderReceived()
        assertEquals(ShizukuRecordingStatus.AUTHORIZED, controller.status.value)
        assertTrue(controller.enabled.value)
    }

    @Test fun `working capture cannot enable recording before all four self-test gestures pass`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        bindRemote(RecordingInputFailure.SERVICE_ERROR,true)
        val controller = ShizukuRecordingController(context,dispatcher);val owner = Any()
        assertTrue(startTest(controller,owner));advanceUntilIdle()
        assertFalse(controller.enabled.value)
        val incomplete = RecordingSelfTest(SelfTestPoint(1f,1f),SelfTestPoint(2f,2f),SelfTestPoint(3f,3f),10f,2f)
        assertFalse(controller.completeSelfTest(owner,incomplete))
        assertFalse(controller.completeSelfTest(Any(),completedTest()))
        assertTrue(controller.completeSelfTest(owner,completedTest()))
        assertTrue(controller.enabled.value)
        assertTrue(context.getSharedPreferences("recording",0).getBoolean("shizuku_adb_recording",false))
        advanceUntilIdle()
        verify(exactly=1) { Shizuku.unbindUserService(any(),any(),true) }
        controller.disable();assertFalse(controller.enabled.value)
    }

    @Test fun `cancelling self-test prevents later completion and releases capture`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        bindRemote(RecordingInputFailure.SERVICE_ERROR,true)
        val controller = ShizukuRecordingController(context,dispatcher);val owner = Any()
        startTest(controller,owner);advanceUntilIdle();controller.stop(owner);advanceUntilIdle()
        assertFalse(controller.completeSelfTest(owner,completedTest()))
        assertFalse(controller.enabled.value)
        verify(exactly=1) { Shizuku.unbindUserService(any(),any(),true) }
    }

    @Test fun `permission revoked before successful result prevents enabling`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        bindRemote(RecordingInputFailure.SERVICE_ERROR,true)
        val controller = ShizukuRecordingController(context,dispatcher);val owner = Any()
        startTest(controller,owner);advanceUntilIdle()
        every { Shizuku.checkSelfPermission() } returns PackageManager.PERMISSION_DENIED
        assertFalse(controller.completeSelfTest(owner,completedTest()))
        assertFalse(controller.enabled.value);controller.stop(owner)
    }

    @Test fun `second self-test cannot replace the active capture owner`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        bindRemote(RecordingInputFailure.SERVICE_ERROR,true)
        val controller = ShizukuRecordingController(context,dispatcher);val owner = Any()
        assertTrue(startTest(controller,owner));advanceUntilIdle()
        assertFalse(startTest(controller,Any()))
        assertTrue(controller.completeSelfTest(owner,completedTest()))
    }

    @Test fun `recorder opening during another capture reports unavailable without replacing its owner`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        bindRemote(RecordingInputFailure.SERVICE_ERROR, true)
        val controller = ShizukuRecordingController(context, dispatcher); val owner = Any()
        assertTrue(startTest(controller, owner)); advanceUntilIdle()
        var unavailable = false
        controller.start(Any(), 1000, 2000, 0, {}, { fail("Busy capture started") }, { unavailable = true })
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(unavailable)
        assertTrue(controller.completeSelfTest(owner, completedTest()))
        verify(exactly = 1) { Shizuku.bindUserService(any(), any()) }
    }

    @Test fun `leaving while connection is pending does not leave a checking state or enable later`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        every { Shizuku.checkSelfPermission() } returns PackageManager.PERMISSION_GRANTED
        every { Shizuku.bindUserService(any(),any()) } just Runs
        every { Shizuku.unbindUserService(any(),any(),true) } just Runs
        val controller = ShizukuRecordingController(context,dispatcher);val owner = Any()
        startTest(controller,owner);runCurrent();controller.stop(owner);advanceUntilIdle()
        assertEquals(ShizukuRecordingStatus.AUTHORIZED,controller.status.value)
        assertFalse(controller.completeSelfTest(owner,completedTest()))
        assertFalse(controller.enabled.value)
        verify(exactly=1) { Shizuku.unbindUserService(any(),any(),true) }
    }

    @Test fun `slow worker removal leaves UI responsive and next capture waits for it`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        bindRemote(RecordingInputFailure.SERVICE_ERROR, true)
        val binds = AtomicInteger()
        val bindThreads = mutableListOf<Thread>()
        every { Shizuku.bindUserService(any(), any()) } answers {
            bindThreads += Thread.currentThread()
            binds.incrementAndGet()
            val connection = secondArg<ServiceConnection>()
            val remote = mockk<IRecordingInputService>()
            val binder = mockk<IBinder>()
            every { binder.queryLocalInterface(any()) } returns remote
            every { remote.uid } returns 2000
            every { remote.start(any(), any(), any(), any()) } returns true
            every { remote.probeDetails } returns "worker64Bit=true"
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                connection.onServiceConnected(ComponentName(context.packageName, RecordingInputService::class.java.name), binder)
            }
        }
        val removalEntered = CountDownLatch(1)
        val releaseRemoval = CountDownLatch(1)
        val removals = AtomicInteger()
        val uiThread = Thread.currentThread()
        every { Shizuku.unbindUserService(any(), any(), true) } answers {
            assertNotSame(uiThread, Thread.currentThread())
            if (removals.incrementAndGet() == 1) {
                removalEntered.countDown()
                check(releaseRemoval.await(10, TimeUnit.SECONDS))
            }
        }
        val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val controller = ShizukuRecordingController(context, io)
        val first = Any()
        val second = Any()
        val started = AtomicInteger()
        try {
            controller.startSelfTest(first, 1000, 2000, 0, {}, { started.incrementAndGet() }, {})
            waitForBackground { started.get() == 1 }
            controller.stop(first)
            assertTrue(removalEntered.await(5, TimeUnit.SECONDS))
            // Calling stop and scheduling another capture returned while removal remains blocked.
            assertTrue(controller.startSelfTest(second, 1000, 2000, 0, {}, { started.incrementAndGet() }, {}))
            runCurrent()
            assertEquals(1, binds.get())
            assertEquals(1, started.get())
            releaseRemoval.countDown()
            waitForBackground { started.get() == 2 }
            assertTrue(bindThreads.all { it !== uiThread })
            controller.stop(second)
            waitForBackground { removals.get() == 2 }
        } finally {
            releaseRemoval.countDown()
            controller.releaseRecording()
            io.close()
        }
    }

    @Test fun `cancel before queued bind skips worker creation and releases its connection`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        bindRemote(RecordingInputFailure.SERVICE_ERROR, true)
        val queue = ArrayDeque<Runnable>()
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        }
        val controller = ShizukuRecordingController(context, io)
        val owner = Any()
        startTest(controller, owner)
        runCurrent()
        controller.stop(owner)
        runCurrent()
        while (queue.isNotEmpty()) queue.removeFirst().run()
        runCurrent()
        verify(exactly = 0) { Shizuku.bindUserService(any(), any()) }
        verify(exactly = 1) { Shizuku.unbindUserService(any(), any(), true) }
        assertFalse(controller.enabled.value)
        assertEquals(ShizukuRecordingStatus.AUTHORIZED, controller.status.value)
    }

    @Test fun `late failure read from cancelled capture cannot disable its replacement`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val remote = bindRemote(RecordingInputFailure.SERVICE_ERROR, true)
        val queue = ArrayDeque<Runnable>()
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        }
        val callbacks = mutableListOf<IRecordingInputCallback>()
        every { remote.start(any(), any(), any(), any()) } answers { callbacks += lastArg<IRecordingInputCallback>(); true }
        fun drain() {
            repeat(20) {
                runCurrent()
                if (queue.isEmpty()) return
                queue.removeFirst().run()
            }
        }
        val controller = ShizukuRecordingController(context, io)
        val first = Any()
        startTest(controller, first); drain()
        callbacks.single().onError()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        runCurrent() // Failure query is queued on IO, before we cancel its capture.
        controller.stop(first)
        val second = Any()
        assertTrue(startTest(controller, second))
        drain()
        assertEquals(2, callbacks.size)
        assertNull(controller.failure.value)
        assertEquals(ShizukuRecordingStatus.AVAILABLE, controller.status.value)
        assertTrue(controller.completeSelfTest(second, completedTest()))
        drain()
    }

    @Test fun `cancelling playback still clears the busy flag and releases its session`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val remote = bindRemote(RecordingInputFailure.SERVICE_ERROR, true)
        val binder = mockk<IBinder>()
        every { remote.asBinder() } returns binder
        every { binder.linkToDeath(any(), any()) } just Runs
        every { binder.unlinkToDeath(any(), any()) } returns true
        every { remote.play(any(), any(), any(), any()) } returns true
        every { remote.stopPlayback() } just Runs
        context.getSharedPreferences("recording", 0).edit().putBoolean("shizuku_adb_recording", true).commit()
        val controller = ShizukuRecordingController(context, dispatcher)
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(TouchPoint(0, 100f, 100f), TouchPoint(1000, 200f, 200f)))))
        val playback = launch {
            controller.beginSession()
            try { controller.replay(gesture) }
            finally { controller.endSession() }
        }
        runCurrent()
        verify(exactly = 1) { remote.play(any(), any(), any(), any()) }
        assertFalse(controller.isAvailable())
        playback.cancel()
        advanceUntilIdle()
        assertTrue(controller.isAvailable())
        verify(exactly = 1) { remote.stopPlayback() }
        verify(exactly = 1) { Shizuku.unbindUserService(any(), any(), true) }
    }
    private fun playbackRemote(complete: Boolean): IRecordingInputService {
        val remote = bindRemote(RecordingInputFailure.SERVICE_ERROR, true)
        val binder = mockk<IBinder>(relaxed = true)
        every { remote.asBinder() } returns binder
        every { remote.stopPlayback() } just Runs
        every { remote.play(any(), any(), any(), any()) } answers {
            if (complete) lastArg<ITouchPlaybackCallback>().onFinished(true)
            true
        }
        context.getSharedPreferences("recording", 0).edit().putBoolean("shizuku_adb_recording", true).commit()
        return remote
    }

    @Test fun `touch timeline validation runs once on the input worker rather than the menu thread`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val caller = Thread.currentThread()
        val gesture = mockk<TouchGesture>()
        every { gesture.strokes } returns emptyList()
        every { gesture.isValid() } answers {
            assertNotSame(caller, Thread.currentThread())
            false
        }
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { input ->
            val controller = ShizukuRecordingController(context, input)
            val replay = launch { assertFalse(controller.replay(gesture)) }
            waitForBackground { replay.isCompleted }
            verify(exactly = 1) { gesture.isValid() }
            verify(exactly = 0) { Shizuku.bindUserService(any(), any()) }
        }
    }

    @Test fun `adjacent touches borrow their parent execution worker until the outer session ends`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        playbackRemote(true)
        val controller = ShizukuRecordingController(context, dispatcher)
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(TouchPoint(0, 100f, 100f), TouchPoint(100, 200f, 200f)))))
        controller.beginSession()
        repeat(2) {
            controller.beginSession()
            try { assertTrue(controller.replay(gesture)) } finally { controller.endSession() }
        }
        verify(exactly = 1) { Shizuku.bindUserService(any(), any()) }
        verify(exactly = 0) { Shizuku.unbindUserService(any(), any(), true) }
        controller.endSession(); advanceUntilIdle()
        verify(exactly = 1) { Shizuku.unbindUserService(any(), any(), true) }
        assertTrue(controller.enabled.value)
    }

    @Test fun `input connection deadline is a reported failure instead of cancelling the caller`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        playbackRemote(true)
        every { Shizuku.bindUserService(any(), any()) } just Runs
        val controller = ShizukuRecordingController(context, dispatcher)
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(TouchPoint(0, 100f, 100f), TouchPoint(100, 200f, 200f)))))
        controller.beginSession()
        val error = runCatching { controller.replay(gesture) }.exceptionOrNull()
        assertTrue(error is RecordingPlaybackTimeout)
        assertEquals(1L, (error as RecordingPlaybackTimeout).diagnosticCode)
        assertEquals(com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.INPUT_TIMEOUT, error.diagnosticReason)
        assertTrue(kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!.isActive)
        controller.endSession(); advanceUntilIdle()
        assertTrue(controller.isAvailable())
    }

    @Test fun `missing replay callback reports its own deadline and clears the busy state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        val remote = playbackRemote(false)
        val controller = ShizukuRecordingController(context, dispatcher)
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(TouchPoint(0, 100f, 100f), TouchPoint(100, 200f, 200f)))))
        controller.beginSession()
        val error = runCatching { controller.replay(gesture) }.exceptionOrNull()
        assertEquals(2L, (error as RecordingPlaybackTimeout).diagnosticCode)
        assertTrue(controller.isAvailable())
        controller.endSession(); advanceUntilIdle()
        verify(exactly = 1) { remote.stopPlayback() }
    }

}
