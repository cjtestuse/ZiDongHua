package com.xm.zidonghua.core.common.actions

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric
import com.xm.zidonghua.core.ui.R
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** A bounded, local-only launch trace. Never reads node text, descendants, screenshots or Intent extras. */
internal class ActivityLaunchDiagnostics(
    private val context: Context,
    private val observationDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val service: () -> AccessibilityService?,
) {
    private val launcher = ActivityLauncher(context)
    private data class Observation(val relation: Long, val count: Long, val reason: Long = 0, val windowId: Int? = null)
    private class Attempt(val request: ActivityLaunchRequest, val target: String?, val started: Long, val configured: Intent) {
        @Volatile var result = ActivityLaunchResult(request.trace, ActivityLaunchStatus.PENDING)
        @Volatile var terminal = false
        var previousWindow: Observation? = null
        var initialWindowId: Int? = null
        var windowChanged = false
        var job: Job? = null
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tokenKey = ByteArray(32).also(SecureRandom()::nextBytes)
    @Volatile private var current: Attempt? = null

    fun result(trace: Long): ActivityLaunchResult? = current?.takeIf { it.request.trace == trace }?.result

    suspend fun awaitResult(trace: Long): ActivityLaunchResult? {
        val attempt = current?.takeIf { it.request.trace == trace } ?: return null
        try {
            attempt.job?.join()
            return attempt.result
        } catch (cancelled: CancellationException) {
            finish(attempt, ActivityLaunchStatus.CANCELLED)
            attempt.job?.cancel()
            throw cancelled
        }
    }

    @Synchronized fun reset() {
        current?.let { old ->
            if (!old.terminal) finish(old, ActivityLaunchStatus.CANCELLED)
            old.job?.cancel()
        }
        current = null
    }

    /** Legacy synchronous entry; automation uses startPrepared so diagnostic IPC never runs on the menu Looper. */
    @Synchronized fun start(configured: Intent, request: ActivityLaunchRequest): ActivityLaunchResult {
        val attempt = reserve(configured, request)
        val bound = service()
        preflight(attempt, attempt.configured, bound)
        if (bound != null) attempt.initialWindowId = observe(attempt.target).windowId
        return dispatch(attempt, bound)
    }

    suspend fun startPrepared(configured: Intent, request: ActivityLaunchRequest): ActivityLaunchResult {
        var reserved: Attempt? = null
        try {
            val (attempt, bound) = withContext(observationDispatcher) {
                val attempt = reserve(configured, request).also { reserved = it }
                val bound = service()
                preflight(attempt, attempt.configured, bound)
                currentCoroutineContext().ensureActive()
                if (bound != null) attempt.initialWindowId = observe(attempt.target).windowId
                attempt to bound
            }
            return withContext(Dispatchers.Main.immediate) {
                currentCoroutineContext().ensureActive()
                dispatch(attempt, bound)
            }
        } catch (cancelled: CancellationException) {
            reserved?.let { finish(it, ActivityLaunchStatus.CANCELLED); it.job?.cancel() }
            throw cancelled
        }
    }

    @Synchronized private fun reserve(configured: Intent, request: ActivityLaunchRequest): Attempt {
        current?.let { old ->
            if (!old.terminal) finish(old, ActivityLaunchStatus.SUPERSEDED)
            old.job?.cancel()
        }
        val attempt = Attempt(request, configured.component?.packageName ?: configured.`package`, SystemClock.elapsedRealtime(), Intent(configured))
        current = attempt
        val intent = Intent(configured).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        record(attempt, DiagnosticEvent.ACTIVITY_START_REQUESTED, mapOf(
            DiagnosticMetric.CONFIG_FLAGS to configured.flags.toLong(), DiagnosticMetric.FLAGS to intent.flags.toLong(),
            DiagnosticMetric.ACTION_KIND to if (intent.action == Intent.ACTION_MAIN) 1L else if (intent.action == null) 0L else 2L,
            DiagnosticMetric.COUNT to (intent.categories?.size ?: 0).toLong(),
            DiagnosticMetric.EXTRA_COUNT to runCatching { (intent.extras?.size() ?: 0).toLong() }.getOrDefault(-1L),
            DiagnosticMetric.TARGET_TOKEN to token(configured.component),
        ))
        return attempt
    }

    @Synchronized private fun dispatch(attempt: Attempt, bound: AccessibilityService?): ActivityLaunchResult {
        if (current !== attempt || attempt.terminal) return attempt.result
        if (bound == null) return reject(attempt, ActivityLaunchFailure.SERVICE_UNAVAILABLE)
        val request = attempt.request
        val intent = Intent(attempt.configured).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            launcher.start(intent, request, bound)
        } catch (failure: Exception) {
            val reason = when (failure) {
                is ActivityNotFoundException -> ActivityLaunchFailure.ACTIVITY_NOT_FOUND
                is SecurityException -> ActivityLaunchFailure.SECURITY_DENIED
                is IllegalArgumentException -> ActivityLaunchFailure.INVALID_ARGUMENT
                is android.util.AndroidRuntimeException -> ActivityLaunchFailure.ANDROID_RUNTIME
                else -> ActivityLaunchFailure.OTHER_EXCEPTION
            }
            DiagnosticLog.record(DiagnosticEvent.ACTION_FAILED, request.metrics() + (DiagnosticMetric.REASON to reason.code), failure)
            return reject(attempt, reason)
        }
        record(attempt, DiagnosticEvent.ACTIVITY_START_DISPATCHED)
        // Ordinary app calls await this bounded observation instead of treating dispatch as success.
        attempt.job = scope.launch {
            try {
                var observedAfterMs = 0L
                for (pause in longArrayOf(0, 100, 400, 1000, 1500, 2000, 2000, 3000, 5000)) {
                    delay(pause)
                    observedAfterMs += pause
                    if (current !== attempt) return@launch
                    val observation = withContext(observationDispatcher) { observe(attempt.target) }
                    val sameWindow = observation.windowId != null && observation.windowId == attempt.previousWindow?.windowId
                    if (attempt.initialWindowId != null && observation.windowId != null &&
                        observation.windowId != attempt.initialWindowId) attempt.windowChanged = true
                    if (observation != attempt.previousWindow) {
                        record(attempt, DiagnosticEvent.LAUNCH_WINDOW_SAMPLE, mapOf(
                            DiagnosticMetric.OBSERVATION to observation.relation,
                            DiagnosticMetric.COUNT to observation.count, DiagnosticMetric.REASON to observation.reason,
                            DiagnosticMetric.FLAGS to if (attempt.windowChanged) 1L else 0L))
                        attempt.previousWindow = observation
                    }
                    if (observation.relation == WINDOW_TARGET) {
                        finish(attempt, ActivityLaunchStatus.TARGET_VISIBLE)
                        return@launch
                    }
                    if (attempt.windowChanged && sameWindow && observedAfterMs >= 500 &&
                        observation.relation in listOf(WINDOW_OTHER, WINDOW_SELF)) {
                        finish(attempt, ActivityLaunchStatus.WINDOW_CHANGED)
                        return@launch
                    }
                }
                val status = if (attempt.windowChanged) ActivityLaunchStatus.WINDOW_CHANGED else when (attempt.previousWindow?.relation) {
                    WINDOW_OTHER -> ActivityLaunchStatus.OTHER_WINDOW
                    WINDOW_UNAVAILABLE -> ActivityLaunchStatus.WINDOW_UNAVAILABLE
                    else -> ActivityLaunchStatus.NO_TARGET_WINDOW
                }
                finish(attempt, status)
                if (request.mode == 0 && current === attempt && status != ActivityLaunchStatus.WINDOW_CHANGED)
                    Toast.makeText(context, R.string.activity_launch_unconfirmed, Toast.LENGTH_LONG).show()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                // The diagnostic observer must never crash, interrupt or change the launched app.
                finish(attempt, ActivityLaunchStatus.WINDOW_UNAVAILABLE)
            }
        }
        return attempt.result
    }

    private fun reject(attempt: Attempt, reason: ActivityLaunchFailure): ActivityLaunchResult {
        attempt.terminal = true
        attempt.result = ActivityLaunchResult(attempt.request.trace, ActivityLaunchStatus.REJECTED, reason)
        record(attempt, DiagnosticEvent.LAUNCH_FINISHED, mapOf(
            DiagnosticMetric.REASON to reason.code, DiagnosticMetric.OBSERVATION to ActivityLaunchStatus.REJECTED.code))
        if (attempt.request.mode == 0)
            Toast.makeText(context, R.string.activity_launch_rejected, Toast.LENGTH_LONG).show()
        return attempt.result
    }

    @Synchronized private fun finish(attempt: Attempt, status: ActivityLaunchStatus) {
        if (attempt.terminal) return
        attempt.terminal = true
        attempt.result = ActivityLaunchResult(attempt.request.trace, status)
        record(attempt, DiagnosticEvent.LAUNCH_FINISHED, mapOf(
            DiagnosticMetric.OBSERVATION to status.code, DiagnosticMetric.REASON to 0L,
            DiagnosticMetric.FLAGS to if (attempt.windowChanged) 1L else 0L))
    }

    private fun record(attempt: Attempt, event: DiagnosticEvent, metrics: Map<DiagnosticMetric, Long> = emptyMap()) =
        DiagnosticLog.record(event, attempt.request.metrics() + metrics +
            (DiagnosticMetric.DURATION_MS to (SystemClock.elapsedRealtime() - attempt.started).coerceAtLeast(0)))

    @Suppress("DEPRECATION")
    private fun preflight(attempt: Attempt, intent: Intent, bound: AccessibilityService?) {
        var lookup = 0L; var state = 0L; var version = -1L
        try {
            val pm = context.packageManager
            val component = intent.component
            val info = if (component != null) pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
                else pm.resolveActivity(intent, 0)?.activityInfo
            if (info == null) lookup = 2L else {
                lookup = 1L
                if (info.enabled) state = state or 1
                if (info.applicationInfo?.enabled == true) state = state or 2
                if (info.exported) state = state or 4
                if (info.applicationInfo?.uid == context.applicationInfo.uid) state = state or 8
                info.permission?.let { permission ->
                    state = state or 16
                    if (runCatching { context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)) state = state or 32
                }
                if (((info.applicationInfo?.flags ?: 0) and android.content.pm.ApplicationInfo.FLAG_SUSPENDED) != 0) state = state or 64
                if (component != null && runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER).setPackage(component.packageName), 0)
                        .any { it.activityInfo?.name == component.className } }.getOrDefault(false)) state = state or 128
                // Optional package visibility must not overwrite the activity lookup result.
                version = runCatching {
                    val pkg = pm.getPackageInfo(info.packageName, 0)
                    if (android.os.Build.VERSION.SDK_INT >= 28) pkg.longVersionCode else pkg.versionCode.toLong()
                }.getOrDefault(-1L)
            }
        } catch (_: PackageManager.NameNotFoundException) { lookup = 2L }
        catch (_: SecurityException) { lookup = 3L }
        catch (_: Exception) { lookup = 0L }
        val overlay = runCatching { if (Settings.canDrawOverlays(context)) 1L else 0L }.getOrDefault(-1L)
        val interactive = runCatching { if (context.getSystemService(PowerManager::class.java).isInteractive) 1L else 0L }.getOrDefault(-1L)
        record(attempt, DiagnosticEvent.LAUNCH_PREFLIGHT, mapOf(DiagnosticMetric.LOOKUP to lookup,
            DiagnosticMetric.TARGET_STATE to state, DiagnosticMetric.TARGET_VERSION to version,
            DiagnosticMetric.SERVICE to if (bound != null) 1L else 0L,
            DiagnosticMetric.SERVICE_FLAGS to runCatching { bound?.serviceInfo?.flags?.toLong() ?: -1L }.getOrDefault(-1L),
            DiagnosticMetric.OVERLAY to overlay, DiagnosticMetric.INTERACTIVE to interactive))
    }

    @Suppress("DEPRECATION")
    private fun observe(target: String?): Observation {
        val bound = service() ?: return Observation(WINDOW_UNAVAILABLE, 0, 1)
        return try {
            val windows = bound.windows
            try {
                var relation = WINDOW_UNAVAILABLE
                var eligible = false
                var windowId: Int? = null
                for (window in windows) {
                    if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION || (!window.isActive && !window.isFocused)) continue
                    eligible = true
                    windowId = window.id
                    val root = window.root ?: continue
                    try {
                        val pkg = root.packageName?.toString() ?: continue
                        if (pkg == target) return Observation(WINDOW_TARGET, windows.size.toLong(), windowId = window.id)
                        relation = if (pkg == context.packageName) WINDOW_SELF else WINDOW_OTHER
                    } finally { root.recycle() }
                }
                Observation(relation, windows.size.toLong(), if (relation != WINDOW_UNAVAILABLE) 0 else if (eligible) 3 else 2, windowId)
            } finally { windows.forEach { it.recycle() } }
        } catch (_: SecurityException) { Observation(WINDOW_UNAVAILABLE, -1, 4) }
        catch (_: Exception) { Observation(WINDOW_UNAVAILABLE, -1, 5) }
    }

    private fun token(component: ComponentName?): Long = try {
        if (component == null) 0 else {
            val mac = Mac.getInstance("HmacSHA256"); mac.init(SecretKeySpec(tokenKey, "HmacSHA256"))
            ByteBuffer.wrap(mac.doFinal(component.flattenToString().toByteArray(Charsets.UTF_8))).long and Long.MAX_VALUE
        }
    } catch (_: Exception) { 0L }

    companion object {
        /** Observation samples: 0=unreadable, 1=target, 2=self, 3=other. No other package identities are stored. */
        const val WINDOW_UNAVAILABLE = 0L
        const val WINDOW_TARGET = 1L
        const val WINDOW_SELF = 2L
        const val WINDOW_OTHER = 3L
    }
}
