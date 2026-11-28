package com.xm.zidonghua.recovery

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** Independent of Room, DataStore and UI preferences, and readable by the recovery process. */
internal class StartupFailureStore(context: Context) {
    private val directory = File(runCatching { context.noBackupFilesDir }.getOrNull()
        ?: File(context.applicationInfo.dataDir, "no_backup"), "startup-recovery")
    private val failureFile get() = AtomicFile(File(directory, "failure.json"))
    private val acknowledgedFile get() = AtomicFile(File(directory, "acknowledged"))

    fun lastFailure(): StartupFailure? {
        val failure = try {
            failureFile.openRead().use { stream ->
                val bytes = stream.readNBytesCompat(16 * 1024)
                StartupFailure.fromJson(JSONObject(bytes.toString(Charsets.UTF_8)))
            }
        } catch (_: java.io.FileNotFoundException) { null }
          catch (_: Exception) { StartupFailure(File(directory, "failure.json").lastModified().coerceAtLeast(1), StartupFailureReason.UNKNOWN) }
        if (failure != null && failure.timestampMs < System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000) {
            runCatching { failureFile.delete() }
            return null
        }
        return failure
    }

    private fun acknowledgedAt(): Long = try {
        acknowledgedFile.openRead().use { it.readNBytesCompat(64).toString(Charsets.US_ASCII).toLong() }
    } catch (_: Exception) { 0 }

    fun pending(): StartupFailure? = lastFailure()?.takeIf { it.timestampMs > acknowledgedAt() }

    fun record(failure: StartupFailure): Boolean = write(failureFile,
        failure.copy(timestampMs = maxOf(failure.timestampMs, acknowledgedAt() + 1)).toJson().toString().toByteArray())

    /** An old retry click must not acknowledge a newer error. Keep the report after acknowledgement. */
    fun acknowledge(expected: StartupFailure?): Boolean {
        val current = pending()
        if (current?.timestampMs != expected?.timestampMs) return false
        return current == null || write(acknowledgedFile, maxOf(System.currentTimeMillis(), current.timestampMs).toString().toByteArray())
    }

    /** Clearing diagnostics also dismisses older OS exits, so they cannot recreate a cleared report. */
    fun clear(): Boolean {
        val cutoff = maxOf(System.currentTimeMillis(), acknowledgedAt(), lastFailure()?.timestampMs ?: 0)
        if (!write(acknowledgedFile, cutoff.toString().toByteArray())) return false
        return runCatching { failureFile.delete(); !failureFile.baseFile.exists() }.getOrDefault(false)
    }

    private fun write(file: AtomicFile, bytes: ByteArray): Boolean {
        var stream: java.io.FileOutputStream? = null
        return try {
            check(directory.isDirectory || directory.mkdirs())
            stream = file.startWrite(); stream.write(bytes); file.finishWrite(stream); true
        } catch (_: Exception) { file.failWrite(stream); false }
    }

    /** OS fallback covers native crashes/ANRs where a Java uncaught handler cannot execute. */
    fun recoverSystemExit(context: Context): StartupFailure? {
        pending()?.let { return it }
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val cutoff = maxOf(acknowledgedAt(), System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)
            val exit = context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, 12)
                .filter { it.processName == context.packageName && it.timestamp > cutoff && it.reason in
                    setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR) }
                .maxByOrNull { it.timestamp } ?: return null
            val failure = StartupFailure(exit.timestamp, when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> StartupFailureReason.NATIVE_CRASH
                ApplicationExitInfo.REASON_ANR -> StartupFailureReason.ANR
                else -> StartupFailureReason.UNKNOWN
            }, exitReason = exit.reason)
            record(failure)
            failure // Still allow viewing/exporting if local storage refused the marker write.
        } catch (_: Exception) { null }
    }
}

internal fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(4096)
    while (out.size() <= limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit + 1 - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    require(out.size() <= limit) { "Recovery file exceeds limit" }
    return out.toByteArray()
}
