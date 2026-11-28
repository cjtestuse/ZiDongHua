package com.xm.zidonghua.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.xm.zidonghua.BuildConfig
import com.xm.zidonghua.ComponentConfig
import android.content.ComponentName
import com.xm.zidonghua.core.common.permissions.model.AccessibilityServiceState
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.xm.zidonghua.recording.shizuku.RecordingInputFailure
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DiagnosticsRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accessibility: LocalAccessibilityServiceConnection,
    private val shizuku: ShizukuRecordingController,
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun export(uri: Uri) = DiagnosticLog.trace(DiagnosticOperation.DIAGNOSTIC_EXPORT, sampled = false) { diagnostic -> withContext(ioDispatcher) {
        DiagnosticLog.record(DiagnosticEvent.DIAGNOSTIC_EXPORT_STARTED)
        try {
            // Snapshot only the app's allowlisted diagnostic files, never dumpsys, logcat, scenes or backups.
            val attachments = DiagnosticLog.snapshot()
            val archive = ByteArrayOutputStream().also { bytes ->
                ZipOutputStream(bytes).use { zip ->
                    fun entry(name: String, data: ByteArray) {
                        zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
                    }
                    entry("device.json", metadata().toString(2).toByteArray())
                    entry("README.txt", README.toByteArray())
                    entry("catalog.json", diagnosticCatalog().toString(2).toByteArray())
                    entry("failure.json", (com.xm.zidonghua.recovery.StartupFailureStore(context).lastFailure()
                        ?.toJson() ?: JSONObject()).toString(2).toByteArray())
                    for (file in attachments) entry("logs/${file.name}", file.bytes)
                }
            }.toByteArray()
            currentCoroutineContext().ensureActive()
            val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream")
            output.use {
                var offset = 0
                while (offset < archive.size) {
                    currentCoroutineContext().ensureActive()
                    val length = minOf(8192, archive.size - offset)
                    it.write(archive, offset, length); offset += length
                }
            }
            currentCoroutineContext().ensureActive()
            DiagnosticLog.record(DiagnosticEvent.DIAGNOSTIC_EXPORT_COMPLETED)
        } catch (cancelled: CancellationException) {
            removeIncompleteDocument(uri)
            throw cancelled
        } catch (failure: Exception) {
            DiagnosticLog.record(DiagnosticEvent.DIAGNOSTIC_EXPORT_FAILED, failure = failure)
            removeIncompleteDocument(uri)
            throw failure
        }
    }

    }

    suspend fun clear() = DiagnosticLog.trace(DiagnosticOperation.DIAGNOSTIC_CLEAR, sampled = false) {
        withContext(ioDispatcher) {
            if (!com.xm.zidonghua.recovery.StartupFailureStore(context).clear()) throw IOException("Could not clear recovery diagnostics")
        }
        DiagnosticLog.clear()
    }

    private fun removeIncompleteDocument(uri: Uri) {
        // The URI belongs to ACTION_CREATE_DOCUMENT; never enumerate or delete any sibling documents.
        try { DocumentsContract.deleteDocument(context.contentResolver, uri) } catch (_: Exception) { }
    }

    private fun metadata(): JSONObject = JSONObject().apply {
        put("format", "zidonghua.diagnostics"); put("formatVersion", 3)
        put("createdAtMs", System.currentTimeMillis())
        put("app", JSONObject().apply {
            val installed = context.packageManager.getPackageInfo(context.packageName, 0)
            put("package", context.packageName); put("version", installed.versionName ?: BuildConfig.VERSION_NAME)
            // ABI-specific APK version codes are overridden after BuildConfig generation.
            @Suppress("DEPRECATION")
            val code = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
            put("versionCode", code)
            put("apkSha256", installedApkSha256(context.applicationInfo.sourceDir) ?: JSONObject.NULL)
        })
        put("device", JSONObject().apply {
            put("sdk", Build.VERSION.SDK_INT); put("android", Build.VERSION.RELEASE)
            put("manufacturer", Build.MANUFACTURER); put("model", Build.MODEL)
            put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            val metrics = context.resources.displayMetrics
            put("screenWidthPx", metrics.widthPixels); put("screenHeightPx", metrics.heightPixels); put("densityDpi", metrics.densityDpi)
        })
        put("state", JSONObject().apply {
            fun optional(key: String, read: () -> Any?) { put(key, runCatching(read).getOrNull() ?: JSONObject.NULL) }
            optional("accessibilityConnected") { accessibility.isServiceStarted() }
            val accessibilityState = AccessibilityServiceState.read(context,
                ComponentName(context.packageName, ComponentConfig.ziDongHuaService.className), accessibility.isServiceStarted())
            put("accessibilitySystemEnabled", accessibilityState.systemEnabled ?: JSONObject.NULL)
            put("accessibilityListedInSettings", accessibilityState.listedInSettings ?: JSONObject.NULL)
            put("accessibilityEnabledByManager", accessibilityState.enabledByManager ?: JSONObject.NULL)
            optional("overlayAllowed") { Settings.canDrawOverlays(context) }
            optional("notificationsAllowed") { NotificationManagerCompat.from(context).areNotificationsEnabled() }
            optional("shizukuStatus") { shizuku.status.value.name }
            optional("shizukuRecordingEnabled") { shizuku.enabled.value }
            optional("shizukuFailure") { shizuku.failure.value?.name }
            if (Build.VERSION.SDK_INT >= 28) optional("backgroundRestricted") {
                context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
            }
            optional("batteryOptimizationExempt") { context.getSystemService(android.os.PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName) }
            optional("powerSaveMode") { context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode }
            optional("privateStorageFreeBytes") { context.filesDir.usableSpace }
        })
        val exits = JSONArray()
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                context.getSystemService(ActivityManager::class.java)
                    .getHistoricalProcessExitReasons(context.packageName, 0, 3).filter { it.timestamp >= System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000 }.forEach { exit ->
                        exits.put(JSONObject().apply {
                            put("timestampMs", exit.timestamp); put("reason", exit.reason); put("status", exit.status)
                        })
                    }
            } catch (_: Exception) { /* Optional OS information must not prevent exporting the app log. */ }
        }
        put("recentProcessExits", exits)
    }

    companion object {
        /** Read only our own installed APK, on export IO; never export its private filesystem path. */
        internal fun installedApkSha256(path: String?): String? = try {
            if (path == null) null else {
                val digest = MessageDigest.getInstance("SHA-256")
                File(path).inputStream().use { stream ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        } catch (_: Exception) { null }
        private val README = """
            ZiDongHua diagnostics / 诊断日志
            device.json: installed APK SHA-256, app version, Android/device specification, permission/recording/background states, and up to three OS process-exit summaries.
            failure.json: most recent failure classification and bounded sanitized code frames, retained after retry for up to seven days. Its timestamp may predate the currently installed APK; APP_BUILD events identify earlier builds.
            logs/: timestamps, fixed event codes, numeric counts and sanitized exception classes/code frames.
            No scene names, parameter values, input text, OCR results, screenshots, gestures, installed-app lists, clipboard content, account/unique device identifiers, network addresses, or full system logs are collected.
            Launch traces contain numeric flags, target version/entry availability and an opaque per-process target token; raw target names/packages/components, extra keys/values, and other foreground app identities are not written.
            日志仅保存在应用本地，常规日志总量不超过1MB，另有不超过16KB的异常摘要；读取或导出时清理7天前记录。导出由用户主动选择位置；文件未加密，分享前请自行查看。
            catalog.json contains the exact operation/kind/outcome/reason/phase tables for this APK. codeOwners identifies compiled app/framework classes only, never target app or user text. Obfuscated frames require the matching APK's R8 mapping retained by the developer.
            PROCESS is a fresh random process session, not a persistent device/user ID. APP_BUILD APK_HASH_0..3 are four signed 64-bit words of our APK SHA-256; format each as 16 lowercase unsigned hex digits and concatenate to identify retained records from older APKs after an update.
            OPERATION_STARTED/PHASE/FINISHED correlate RUN and TRACE/PARENT, with RULE/ACTION/CONDITION/STEP positions and KIND. COMPLETED means that function returned; DISPATCHED means the API call was sent, not that another app displayed or applied it. Read child operations for Android callbacks and explicit rejections.
            High-rate operations retain totals and at most one detailed trace per key/minute, plus the first new outcome/rejection/exception class. Debug/manual mutations remain individually traced. No per-frame pixel, OCR, point, coordinate, key or text payload is logged.
            runtime-state.log is a bounded numeric checkpoint: active phases/age and per-run totals, success/failure/cancellation/unmet/suppression counts and maximum duration. RUN=0 totals aggregate standalone calls. runtime-previous.log retains the preceding process's checkpoint, which may predate an app update. Neither is proof that an unfinished operation caused a process kill.
            HEALTH_SAMPLE records only this process's CPU time, PSS/heap, battery percentage, thermal/interactivity state and foreground/activity counts. Samples/checkpoints occur at most once a minute while the app or an operation is active. The main-thread probe is every five seconds only during that period; a delay of ten seconds records MAIN_THREAD_STALLED and a bounded code stack, with recovery separately recorded. It is not an OS-confirmed ANR.
            UI_STATE records code owner and lifecycle phase 0 create/1 start/2 resume/3 pause/4 stop/5 destroy. UI_ACTION INDEX is a compiled view resource ID; no view text or input values are inspected.
            PERMISSION_STATE phase 0 check/1 request/2 result identifies permission code classes. SHIZUKU_CAPTURE capability FLAGS bits 1 worker64Bit/2 mtXY/4 mtSlot/8 trackingId, COUNT=touch devices, ERROR_CODE=MT_QUERY errno when available; raw probe text/device paths are excluded.
            ACCESSIBILITY_STATE PHASE=0 permission check/1 home resumed/2 Android connected/3 app ready/4 unbound/5 destroyed/6 recent task removed. FLAGS bits 1 app connection/2 system accessibility enabled/4 our component listed in settings/8 our component enabled by AccessibilityManager. CONFIG_FLAGS uses the same bits for successfully readable values; a missing known bit means unknown, not disabled. Only our component is compared in memory; other enabled service identities are never retained. No task-removed callback is guaranteed after a process kill; absence is not proof that the user did not dismiss the task.
            RECORDING MODE=-1 initializing/0 overlay interception/1 Shizuku passive/2 accessibility input. The later OPERATION_PHASE records the actual selected capture method. TOUCH_REPLAY mode 0 accessibility/1 authorized ADB; no gesture coordinates are logged.
            LOG_ENTRIES_DROPPED REASON=2 counts suppressed duplicate low-level error callbacks; KIND is the zero-based index in catalog.events. First new reasons/types are preserved; it is separate from queue-overflow DROPPED counts.
            Optional state readings that fail become null and do not prevent exporting available records.
            A local writer failure can still export runtime-state.log and log-status.log from memory. Missing records can reflect sampling, bounded eviction, queue drops, expiration, or abrupt termination; do not invent a cause from a missing end event.
            Event timestamps are Unix epoch milliseconds. A missing event can result from retention, queue limits, a process kill, or a storage error.
            MODE: recording uses 0=rules, 1=actions; debug uses the shared rule/action cursor.
            PROJECTION_FAILED REASON=1: no frame before validation timeout.
            ACTIVITY_START_REQUESTED: application/activity launch requested; ACTION_FAILED records explicit rejection.
            ACTIVITY_START_DISPATCHED: the launch API returned without an exception; this does not confirm OS admission or that the target became visible. No raw target identity or parameter values are logged.
            Launch trace: TRACE=attempt, RUN=execution, RULE/ACTION=zero-based configured priorities, MODE=0 ordinary/1 debug/2 direct; ADVANCED=0 simple/1 advanced/-1 unknown.
            LAUNCH_RULE_GATE REASON=0 eligible,1 disabled,2 repetition limit,3 cooldown,4 conditions unmet. Only state changes are logged, never every frame. RULE_START_SKIPPED REASON=1 no enabled complete rules.
            LAUNCH_ACTION_ENTERED -> ACTIVITY_START_REQUESTED -> LAUNCH_PREFLIGHT -> ACTIVITY_START_DISPATCHED -> LAUNCH_WINDOW_SAMPLE -> LAUNCH_FINISHED. Mapping failures use LAUNCH_MAPPING_FAILED.
            LAUNCH_DISPATCH_ATTEMPT CHANNEL=1 system LauncherApps/2 AccessibilityService.startActivity; REASON=0 attempt,2 missing activity,3 security denial,6 other launcher error before fallback. Advanced intents and intents with extras retain the direct route.
            PREFLIGHT LOOKUP=0 unavailable/1 found/2 unresolved/3 denied; TARGET_STATE bits: 1 declared enabled,2 app enabled,4 exported,8 same uid,16 permission required,32 permission granted,64 suspended,128 launcher entry. Checks are observations, not additional launch restrictions.
            LAUNCH_WINDOW_SAMPLE OBSERVATION=0 unreadable/1 target/2 self/3 other. Samples occur only during the fifteen seconds after a launch; only package-name equality is checked in memory, with no window text or children read.
            WINDOW_SAMPLE COUNT=window count; REASON=0 readable/1 service unavailable/2 no active or focused application window/3 root or package unavailable/4 permission denial/5 read error. PREFLIGHT SERVICE_FLAGS records accessibility capabilities for diagnosing unavailable windows.
            LAUNCH_FINISHED OBSERVATION=0 pending/1 target window observed/2 unchanged other window/3 unreadable/4 rejected/5 superseded/6 cancelled/7 no target window/8 foreground window changed without confirming target identity (for example a login handoff). FLAGS bit 1 records whether the active application window changed from the pre-launch window; raw window IDs are never logged. A changed window remains an unconfirmed identity, not proof of OS or OEM blocking. Ordinary calls allow this handoff; unchanged unconfirmed windows stop later actions.
            LAUNCH_FINISHED REASON=0 none/1 service unavailable/2 activity missing/3 security denial/4 bad argument/5 Android runtime/6 other exception/7 malformed configuration. Ordinary application actions now await the window result; an unchanged unconfirmed result rejects the ACTION with TARGET_NOT_OBSERVED and ERROR_CODE=8; unreadable-window and cross-app-handoff results retain DISPATCHED rather than claiming visible success. No exception messages are retained.
            NAVIGATION_WAIT observes application-window IDs, focus and bounds only, with a 600ms minimum, 250ms quiet interval and 2500ms maximum. Unreadable windows use a bounded 800ms fallback (UNMET/UNSUPPORTED); continuously changing windows stop later input (NAVIGATION_NOT_SETTLED). No window identities or bounds are logged. Navigation request acceptance is distinct from window stability.
            原始目标包名、组件、附加参数、页面内容均不写入日志。目标仅使用进程内随机密钥产生的别名；密钥不保存、不导出，不能作为跨进程设备标识。
            SHIZUKU_* REASON: ${RecordingInputFailure.entries.mapIndexed { index, value -> "$index=${value.name}" }.joinToString(", ")}
        """.trimIndent()
    }
}
