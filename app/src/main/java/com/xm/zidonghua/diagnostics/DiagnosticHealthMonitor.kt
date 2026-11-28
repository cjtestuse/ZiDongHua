package com.xm.zidonghua.diagnostics

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.*
import com.xm.zidonghua.core.base.diagnostics.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Observe only this process. No wake lock, system logs, other app names, or permanent background timer. */
internal class DiagnosticHealthMonitor(
    private val application: Application,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nowMs: () -> Long = SystemClock::elapsedRealtime,
    postMain: (((() -> Unit)) -> Unit)? = null,
    private val activeOperations: () -> Int = DiagnosticLog::activeCount,
) : Application.ActivityLifecycleCallbacks {
    private val foreground = AtomicInteger()
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val postMain = postMain ?: { task: () -> Unit -> main.post(task); Unit }
    private var job: Job? = null
    private var closed = false
    private var lastHealthSampleMs = Long.MIN_VALUE

    fun start() {
        application.registerActivityLifecycleCallbacks(this)
        DiagnosticLog.onActive(::ensureMonitoring)
        scope.launch(Dispatchers.IO) {
            // Hash our own APK once per process off the main thread, so retained records can be
            // assigned to the exact build even after an update. Four numeric words contain no user ID.
            val hash = DiagnosticsRepository.installedApkSha256(application.applicationInfo.sourceDir) ?: return@launch
            val keys = listOf(DiagnosticMetric.APK_HASH_0, DiagnosticMetric.APK_HASH_1,
                DiagnosticMetric.APK_HASH_2, DiagnosticMetric.APK_HASH_3)
            val metrics = keys.mapIndexed { index, key -> key to hash.substring(index * 16, index * 16 + 16).toULong(16).toLong() }.toMap()
            DiagnosticLog.record(DiagnosticEvent.APP_BUILD, metrics)
        }
    }

    @Synchronized private fun ensureMonitoring() {
        if (closed) return
        if (job?.isActive == true) return
        job = scope.launch(start = CoroutineStart.LAZY) {
            var sentAt = 0L
            var stalled = false
            val acknowledged = AtomicBoolean(true)
            try {
                while (isActive && (foreground.get() > 0 || activeOperations() > 0)) {
                    val now = nowMs()
                    if (!acknowledged.get() && now - sentAt >= 10_000 && !stalled) {
                        stalled = true
                        val codeFrames = Throwable().apply { stackTrace = Looper.getMainLooper().thread.stackTrace.take(8).toTypedArray() }
                        DiagnosticLog.record(DiagnosticEvent.MAIN_THREAD_STALLED,
                            mapOf(DiagnosticMetric.DURATION_MS to now - sentAt), codeFrames)
                    } else if (acknowledged.get() && stalled) {
                        DiagnosticLog.record(DiagnosticEvent.MAIN_THREAD_RECOVERED,
                            mapOf(DiagnosticMetric.DURATION_MS to now - sentAt))
                        stalled = false
                    }
                    if (acknowledged.get()) {
                        sentAt = now; acknowledged.set(false)
                        postMain { acknowledged.set(true) }
                    }
                    if (lastHealthSampleMs == Long.MIN_VALUE || now - lastHealthSampleMs >= 60_000) {
                        sampleHealth(foreground.get() > 0)
                        DiagnosticLog.checkpoint()
                        lastHealthSampleMs = now
                    }
                    delay(5_000)
                }
            } finally {
                DiagnosticLog.checkpoint()
                synchronized(this@DiagnosticHealthMonitor) { job = null }
                if (foreground.get() > 0 || activeOperations() > 0) ensureMonitoring()
            }
        }
        job?.start()
    }

    internal fun stop() {
        synchronized(this) { closed = true; job?.cancel() }
        application.unregisterActivityLifecycleCallbacks(this)
    }

    internal fun sampleHealth(isForeground: Boolean) {
        // Optional OS readings must never break the operation being diagnosed.
        runCatching {
            val runtime = Runtime.getRuntime()
            val battery = application.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val power = application.getSystemService(PowerManager::class.java)
            DiagnosticLog.record(DiagnosticEvent.HEALTH_SAMPLE, mapOf(
                DiagnosticMetric.CPU_MS to Process.getElapsedCpuTime(),
                DiagnosticMetric.PSS_KB to runCatching { Debug.getPss() }.getOrDefault(-1),
                DiagnosticMetric.HEAP_KB to (runtime.totalMemory() - runtime.freeMemory()) / 1024,
                DiagnosticMetric.BATTERY to if (level >= 0 && scale > 0) level.toLong() * 100 / scale else -1,
                DiagnosticMetric.THERMAL to if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus.toLong() else -1,
                DiagnosticMetric.INTERACTIVE to if (power.isInteractive) 1 else 0,
                DiagnosticMetric.FOREGROUND to if (isForeground) 1 else 0,
                DiagnosticMetric.ACTIVE to DiagnosticLog.activeCount().toLong(),
            ))
        }
    }

    override fun onActivityResumed(activity: Activity) {
        DiagnosticLog.record(DiagnosticEvent.UI_STATE, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(activity.javaClass), DiagnosticMetric.PHASE to 2L))
        foreground.incrementAndGet(); com.xm.zidonghua.recovery.StartupCrashHandler.foreground(true); ensureMonitoring()
    }
    override fun onActivityPaused(activity: Activity) { foreground.updateAndGet { (it - 1).coerceAtLeast(0) }; com.xm.zidonghua.recovery.StartupCrashHandler.foreground(foreground.get() > 0) }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
