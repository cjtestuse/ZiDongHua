package com.xm.zidonghua.recording.shizuku

import com.xm.zidonghua.core.base.diagnostics.*

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class ShizukuRecordingStatus {
    NOT_INSTALLED, NOT_RUNNING, NEED_PERMISSION, ADB_REQUIRED, AUTHORIZED, CHECKING, AVAILABLE, INPUT_UNAVAILABLE, FAILED,
}

@Singleton
class ShizukuRecordingController internal constructor(private val context: Context, private val inputDispatcher: CoroutineDispatcher) : com.xm.zidonghua.core.common.actions.gesture.TouchGestureInjector {
    @Inject constructor(@ApplicationContext context: Context) : this(context, Dispatchers.IO)
    private val preferences = context.getSharedPreferences("recording", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val mutableEnabled = MutableStateFlow(preferences.getBoolean("shizuku_adb_recording", false))
    val enabled = mutableEnabled.asStateFlow()
    private val mutableStatus = MutableStateFlow(ShizukuRecordingStatus.NOT_RUNNING)
    val status = mutableStatus.asStateFlow()
    private val mutableFailure = MutableStateFlow<RecordingInputFailure?>(null)
    val failure = mutableFailure.asStateFlow()
    private val mutableCheckFailures = MutableSharedFlow<RecordingInputFailure>(extraBufferCapacity = 1)
    val checkFailures = mutableCheckFailures.asSharedFlow()
    var probeDetails: String = ""
        private set
    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, RecordingInputService::class.java.name))
        .daemon(false).tag("recording-adb-input").version(4).processNameSuffix("recording_adb_input")
    @Volatile private var connection: ServiceConnection? = null
    private var service: IRecordingInputService? = null
    // Bind and remove use synchronous Binder calls. Serialize them off the UI thread so
    // a late removal cannot terminate the worker belonging to the next capture.
    private val remoteLifecycle = Mutex()
    private var disconnectJob: Job? = null
    private var work: Job? = null
    private var generation = 0
    @Volatile private var owner: Any? = null
    private var selfTestOwner: Any? = null
    private var onFailure: (() -> Unit)? = null
    private var started = false
    private var diagnosticCapture: DiagnosticSpan? = null
    private var binderReady = false
    @Volatile private var playbackActive = false
    private var playbackSessions = 0

    init {
        Shizuku.addBinderReceivedListenerSticky { binderReady = true; refresh() }
        Shizuku.addBinderDeadListener {
            handler.post { binderReady = false; unavailable(ShizukuRecordingStatus.NOT_RUNNING) }
        }
        Shizuku.addRequestPermissionResultListener { requestCode, result ->
            if (requestCode == PERMISSION_REQUEST) {
                refresh()
                if (result != PackageManager.PERMISSION_GRANTED) unavailable(ShizukuRecordingStatus.NEED_PERMISSION)
            }
        }
        refresh()
    }

    private var diagnosticStatus: ShizukuRecordingStatus? = null
    private fun recordStatus() {
        if (diagnosticStatus == mutableStatus.value) return
        diagnosticStatus = mutableStatus.value
        DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.OPERATION to DiagnosticOperation.SHIZUKU_CHECK.code,
            DiagnosticMetric.OBSERVATION to mutableStatus.value.ordinal.toLong(), DiagnosticMetric.ERROR_CODE to (mutableFailure.value?.ordinal?.toLong() ?: -1L)))
    }

    fun refresh() {
        if (mutableStatus.value == ShizukuRecordingStatus.CHECKING && work?.isActive == true) return
        mutableStatus.value = when {
            !runCatching { context.packageManager.getPackageInfo(MANAGER_PACKAGE, 0) }.isSuccess -> ShizukuRecordingStatus.NOT_INSTALLED
            !binderReady || !Shizuku.pingBinder() -> ShizukuRecordingStatus.NOT_RUNNING
            !runCatching { isAdbShellUid(Shizuku.getUid()) }.getOrDefault(false) -> ShizukuRecordingStatus.ADB_REQUIRED
            !runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false) -> ShizukuRecordingStatus.NEED_PERMISSION
            else -> when (mutableStatus.value) {
                ShizukuRecordingStatus.AVAILABLE, ShizukuRecordingStatus.INPUT_UNAVAILABLE, ShizukuRecordingStatus.FAILED -> mutableStatus.value
                else -> ShizukuRecordingStatus.AUTHORIZED
            }
        }
        recordStatus()
        if (mutableStatus.value in setOf(ShizukuRecordingStatus.ADB_REQUIRED, ShizukuRecordingStatus.NEED_PERMISSION)) {
            if (owner != null) unavailable(mutableStatus.value)
            else persistEnabled(false)
        }
    }

    fun requestPermission() {
        DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.OPERATION to DiagnosticOperation.SHIZUKU_CHECK.code,
            DiagnosticMetric.PHASE to 1L))
        refresh()
        if (mutableStatus.value != ShizukuRecordingStatus.NEED_PERMISSION) return
        runCatching { Shizuku.requestPermission(PERMISSION_REQUEST) }
            .onFailure { fail(ShizukuRecordingStatus.FAILED, RecordingInputFailure.SERVICE_CONNECTION) }
    }

    fun disable() {
        persistEnabled(false)
        if (owner != null) unavailable(ShizukuRecordingStatus.AUTHORIZED)
        else disconnect()
    }

    internal fun startSelfTest(
        recordingOwner: Any, width: Int, height: Int, rotation: Int,
        onEvent: (MotionEvent) -> Unit, onStarted: () -> Unit, onUnavailable: () -> Unit,
    ): Boolean {
        refresh()
        if (!hasAdbPermission() || owner != null || playbackActive) {
            DiagnosticLog.begin(DiagnosticOperation.SHIZUKU_CHECK, sampled = false).finish(DiagnosticOutcome.REJECTED,
                if (!hasAdbPermission()) DiagnosticReason.PERMISSION_DENIED else DiagnosticReason.BUSY)
            return false
        }
        DiagnosticLog.record(DiagnosticEvent.SHIZUKU_CHECK_STARTED)
        persistEnabled(false)
        startCapture(recordingOwner, width, height, rotation, onEvent, onStarted, onUnavailable, selfTest = true)
        return true
    }

    internal fun completeSelfTest(recordingOwner: Any, test: RecordingSelfTest): Boolean {
        if (owner !== recordingOwner || selfTestOwner !== recordingOwner || !started ||
            test.stage != SelfTestStage.PASSED || !hasAdbPermission()) return false
        stop(recordingOwner)
        mutableStatus.value = ShizukuRecordingStatus.AVAILABLE
        DiagnosticLog.record(DiagnosticEvent.SHIZUKU_CHECK_PASSED)
        persistEnabled(true)
        return true
    }

    fun start(
        recordingOwner: Any, width: Int, height: Int, rotation: Int,
        onEvent: (MotionEvent) -> Unit, onStarted: () -> Unit, onUnavailable: () -> Unit,
    ) = startCapture(recordingOwner, width, height, rotation, onEvent, onStarted, onUnavailable, selfTest = false)

    private fun startCapture(
        recordingOwner: Any, width: Int, height: Int, rotation: Int,
        onEvent: (MotionEvent) -> Unit, onStarted: () -> Unit, onUnavailable: () -> Unit, selfTest: Boolean,
    ) {
        if (playbackActive || (owner != null && owner !== recordingOwner)) {
            DiagnosticLog.begin(DiagnosticOperation.SHIZUKU_CAPTURE).finish(DiagnosticOutcome.REJECTED, DiagnosticReason.BUSY)
            android.util.Log.w("ShizukuRecording", "Capture busy: playback=$playbackActive, anotherCapture=${owner != null && owner !== recordingOwner}")
            // Overlay resume precedes RESUMED. Deliver failure afterwards so the recorder can
            // safely fall back, without replacing another capture or crashing during navigation.
            handler.post { onUnavailable() }
            return
        }
        work?.cancel()
        disconnect()
        val session = ++generation
        diagnosticCapture?.finish(DiagnosticOutcome.CANCELLED, DiagnosticReason.STALE_SESSION)
        diagnosticCapture = DiagnosticLog.begin(DiagnosticOperation.SHIZUKU_CAPTURE,
            mapOf(DiagnosticMetric.MODE to if (selfTest) 1L else 0L), sampled = false)
        diagnosticCapture?.phase(DiagnosticPhase.PREPARING)
        owner = recordingOwner
        selfTestOwner = recordingOwner.takeIf { selfTest }
        onFailure = onUnavailable
        started = false
        mutableFailure.value = null
        probeDetails = ""
        if (selfTest) mutableStatus.value = ShizukuRecordingStatus.CHECKING
        var downTime = 0L
        val callback = object : IRecordingInputCallback.Stub() {
            override fun onTouch(eventTimeMs: Long, action: Int, ids: IntArray, xs: FloatArray, ys: FloatArray) {
                handler.post {
                    if (session != generation || owner !== recordingOwner || !started) return@post
                    if (action == MotionEvent.ACTION_DOWN) downTime = eventTimeMs
                    if (downTime == 0L || ids.size !in 1..10 || ids.size != xs.size || ids.size != ys.size) return@post
                    val event = MotionEvent.obtain(downTime, eventTimeMs, action, ids.size,
                        Array(ids.size) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } },
                        Array(ids.size) { i -> MotionEvent.PointerCoords().apply { x = xs[i]; y = ys[i]; pressure = 1f; size = 1f } },
                        0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { onEvent(event) } finally { event.recycle() }
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) downTime = 0L
                }
            }
            override fun onError() {
                handler.post {
                    if (session != generation) return@post
                    val remote = service
                    scope.launch {
                        val reason = withContext(inputDispatcher) {
                            runCatching { RecordingInputFailure.fromRemote(remote?.failureReason) }
                                .getOrDefault(RecordingInputFailure.SERVICE_ERROR)
                        }
                        if (session != generation) return@launch
                        mutableFailure.value = reason
                        unavailable(ShizukuRecordingStatus.INPUT_UNAVAILABLE)
                    }
                }
            }
        }
        work = scope.launch(DiagnosticContextElement(diagnosticCapture?.context ?: DiagnosticLog.context)) {
            try {
                check((selfTest || mutableEnabled.value) && hasAdbPermission())
                val remote = connect()
                val (reason, details) = withContext(inputDispatcher) {
                    when {
                        !isAdbShellUid(remote.uid) -> RecordingInputFailure.ADB_REQUIRED to ""
                        remote.start(width, height, rotation, callback) -> null to remote.probeDetails
                        else -> RecordingInputFailure.fromRemote(remote.failureReason) to remote.probeDetails
                    }
                }
                if (session != generation) return@launch
                probeDetails = details
                if (reason != null) {
                    mutableFailure.value = reason
                    unavailable(if (reason == RecordingInputFailure.ADB_REQUIRED) ShizukuRecordingStatus.ADB_REQUIRED else ShizukuRecordingStatus.INPUT_UNAVAILABLE)
                    return@launch
                }
                mutableStatus.value = ShizukuRecordingStatus.AVAILABLE
                started = true
                diagnosticCapture?.phase(DiagnosticPhase.EXECUTING)
                onStarted()
            } catch (_: TimeoutCancellationException) { if (session == generation) {
                mutableFailure.value = RecordingInputFailure.SERVICE_CONNECTION
                unavailable(ShizukuRecordingStatus.FAILED)
            } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (session == generation) {
                val disconnected = service == null
                mutableFailure.value = if (disconnected) RecordingInputFailure.SERVICE_CONNECTION else RecordingInputFailure.SERVICE_ERROR
                unavailable(if (disconnected) ShizukuRecordingStatus.FAILED else ShizukuRecordingStatus.INPUT_UNAVAILABLE)
            } }
        }
    }

    fun stop(recordingOwner: Any) {
        if (owner !== recordingOwner) return
        diagnosticCapture?.finish()
        diagnosticCapture = null
        generation++
        owner = null
        selfTestOwner = null
        onFailure = null
        started = false
        work?.cancel()
        work = null
        disconnect()
        if (mutableStatus.value == ShizukuRecordingStatus.CHECKING) refresh()
    }

    fun releaseRecording() {
        owner?.let(::stop)
        playbackSessions = 0
        disconnect()
    }

    override suspend fun beginSession() = withContext(Dispatchers.Main.immediate) { playbackSessions++; Unit }
    override suspend fun endSession() = withContext(NonCancellable + Dispatchers.Main.immediate) {
        playbackSessions = (playbackSessions - 1).coerceAtLeast(0)
        if (playbackSessions == 0 && owner == null) disconnect()
    }

    override fun isAvailable(): Boolean = enabled.value && hasAdbPermission() && owner == null && !playbackActive
    override suspend fun replay(gesture: com.xm.zidonghua.core.base.gesture.TouchGesture): Boolean = DiagnosticLog.trace(DiagnosticOperation.SHIZUKU_REPLAY, mapOf(DiagnosticMetric.COUNT to gesture.strokes.size.toLong()), sampled = true) { diagnostic ->
        // Large recordings must not walk their full touch timeline on the menu's UI thread.
        val validGesture = withContext(inputDispatcher) { gesture.isValid() }
        val value = withContext(Dispatchers.Main.immediate) {
        if (!isAvailable() || !validGesture) {
            diagnostic.finish(DiagnosticOutcome.REJECTED, if (!validGesture) DiagnosticReason.INVALID_CONFIGURATION
                else if (!hasAdbPermission()) DiagnosticReason.PERMISSION_DENIED else DiagnosticReason.BUSY)
            return@withContext false
        }
        playbackActive = true
        val connectionOwner = connection
        var remote: IRecordingInputService? = null
        var death: IBinder.DeathRecipient? = null
        val pipe = android.os.ParcelFileDescriptor.createPipe()
        try {
            remote = service ?: connect()
            if (!isAdbShellUid(withContext(inputDispatcher) { remote.uid })) {
                diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.PERMISSION_DENIED)
                return@withContext false
            }
            val size = android.graphics.Point()
            @Suppress("DEPRECATION")
            context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).getRealSize(size)
            coroutineScope {
                val writer = launch(inputDispatcher) {
                    android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { output ->
                        output.write(kotlinx.serialization.json.Json.encodeToString(com.xm.zidonghua.core.base.gesture.TouchGesture.serializer(), gesture).toByteArray())
                    }
                }
                val success = withTimeoutOrNull(gesture.durationMs + 15_000L) { withContext(inputDispatcher) {
                    suspendCancellableCoroutine<Boolean> { continuation ->
                        val callback = object : ITouchPlaybackCallback.Stub() {
                            override fun onFinished(success: Boolean) { if (continuation.isActive) continuation.resume(success) }
                        }
                        val recipient = IBinder.DeathRecipient { if (continuation.isActive) continuation.resume(false) }
                        death = recipient
                        remote.asBinder().linkToDeath(recipient, 0)
                        continuation.invokeOnCancellation { runCatching { remote.asBinder().unlinkToDeath(recipient, 0) } }
                        try {
                            if (!remote.play(pipe[0], size.x, size.y, callback) && continuation.isActive) continuation.resume(false)
                        } catch (_: Exception) { if (continuation.isActive) continuation.resume(false) }
                    }
                } } ?: throw RecordingPlaybackTimeout(2)
                if (!success) { pipe.forEach { runCatching { it.close() } }; writer.cancel() }
                writer.join()
                success
            }
        } finally {
            withContext(NonCancellable) {
                withContext(inputDispatcher) {
                    runCatching { remote?.stopPlayback() }
                    death?.let { recipient -> runCatching { remote?.asBinder()?.unlinkToDeath(recipient, 0) } }
                    pipe.forEach { runCatching { it.close() } }
                }
                if (connectionOwner == null && playbackSessions == 0) disconnect()
                playbackActive = false
            }
        }
    }
        if (!value) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SYSTEM_REJECTED)
        value
    }

    private fun recordInputCapabilities() {
        val keys = listOf("worker64Bit", "mtXY", "mtSlot", "trackingId")
        val flags = keys.foldIndexed(0L) { index, value, key ->
            if (Regex("(?:^|;)" + key + "=true(?:;|$)").containsMatchIn(probeDetails)) value or (1L shl index) else value
        }
        val count = Regex("(?:^|;)touchDevices=([0-9]{1,4})(?:;|$)").find(probeDetails)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        val errno = Regex("(?:^|[;:])MT_QUERY:([0-9]{1,4})(?:;|$)").find(probeDetails)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.OPERATION to DiagnosticOperation.SHIZUKU_CAPTURE.code,
            DiagnosticMetric.FLAGS to flags, DiagnosticMetric.COUNT to count, DiagnosticMetric.ERROR_CODE to errno))
    }

    private fun persistEnabled(value: Boolean) {
        preferences.edit().putBoolean("shizuku_adb_recording", value).apply()
        mutableEnabled.value = value
        DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.OPERATION to DiagnosticOperation.SHIZUKU_CHECK.code,
            DiagnosticMetric.OUTCOME to if (value) DiagnosticOutcome.COMPLETED.code else DiagnosticOutcome.SKIPPED.code))
    }

    private fun fail(status: ShizukuRecordingStatus, reason: RecordingInputFailure) {
        recordInputCapabilities()
        DiagnosticLog.record(DiagnosticEvent.SHIZUKU_CHECK_FAILED, mapOf(DiagnosticMetric.REASON to reason.ordinal.toLong()))
        mutableFailure.value = reason
        mutableStatus.value = status
        recordStatus()
        persistEnabled(false)
        mutableCheckFailures.tryEmit(reason)
    }

    private fun hasAdbPermission(): Boolean = runCatching {
        binderReady && Shizuku.pingBinder() && isAdbShellUid(Shizuku.getUid()) && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun unavailable(status: ShizukuRecordingStatus) {
        diagnosticCapture?.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SERVICE_UNAVAILABLE,
            metrics = mapOf(DiagnosticMetric.ERROR_CODE to (mutableFailure.value?.ordinal?.toLong() ?: -1L)))
        recordInputCapabilities()
        mutableFailure.value?.let { reason ->
            DiagnosticLog.record(DiagnosticEvent.SHIZUKU_INPUT_FAILED, mapOf(DiagnosticMetric.REASON to reason.ordinal.toLong()))
        }
        mutableStatus.value = status
        recordStatus()
        persistEnabled(false)
        val callback = onFailure
        owner?.let(::stop)
        if (owner == null) disconnect()
        callback?.invoke()
    }

    private suspend fun connect(): IRecordingInputService = DiagnosticLog.trace(DiagnosticOperation.SHIZUKU_CONNECT, sampled = false) { diagnostic ->
        val value = withTimeoutOrNull<IRecordingInputService>(6000L) {
        disconnectJob?.join()
        suspendCancellableCoroutine<IRecordingInputService> { continuation ->
            val clientConnection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    if (connection !== this || !continuation.isActive) return
                    service = IRecordingInputService.Stub.asInterface(binder)
                    continuation.resume(checkNotNull(service))
                }
                override fun onServiceDisconnected(name: ComponentName) {
                    if (connection === this) unavailable(ShizukuRecordingStatus.NOT_RUNNING)
                }
            }
            connection = clientConnection
            continuation.invokeOnCancellation {
                handler.post { if (connection === clientConnection) disconnect() }
            }
            scope.launch(inputDispatcher) {
                remoteLifecycle.withLock {
                    if (connection !== clientConnection || !continuation.isActive) return@withLock
                    try { Shizuku.bindUserService(args, clientConnection) }
                    catch (failure: Exception) { if (continuation.isActive) continuation.resumeWithException(failure) }
                }
            }
        }
    } ?: throw RecordingPlaybackTimeout(1)
        diagnostic.finish()
        value
    }

    private fun disconnect() {
        val oldConnection = connection ?: return
        connection = null
        service = null
        // Removing the non-daemon UserService terminates getevent, including on app death.
        disconnectJob = scope.launch(inputDispatcher) {
            remoteLifecycle.withLock {
                runCatching { Shizuku.unbindUserService(args, oldConnection, true) }
            }
        }
    }

    companion object {
        const val MANAGER_PACKAGE = "moe.shizuku.privileged.api"
        private const val PERMISSION_REQUEST = 7312
    }
}

/** Internal deadlines are operational failures; caller cancellation still propagates unchanged. */
internal class RecordingPlaybackTimeout(override val diagnosticCode: Long) : IllegalStateException("触摸服务响应超时，请检查 Shizuku 授权后重试。"), DiagnosticFailure {
    override val diagnosticReason = DiagnosticReason.INPUT_TIMEOUT
}
