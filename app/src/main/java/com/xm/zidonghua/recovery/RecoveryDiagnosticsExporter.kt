package com.xm.zidonghua.recovery

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import com.xm.zidonghua.diagnostics.DiagnosticsRepository
import com.xm.zidonghua.diagnostics.diagnosticCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** No database, settings repository, user-service binding, screenshots, configuration or system log access. */
internal class RecoveryDiagnosticsExporter(private val context: Context) {
    suspend fun export(uri: Uri, failure: StartupFailure?) = withContext(Dispatchers.IO) {
        try {
            var dropped = 0
            val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
            val bytes = ByteArrayOutputStream().also { output ->
                ZipOutputStream(output).use { zip ->
                    suspend fun entry(name: String, data: ByteArray) {
                        currentCoroutineContext().ensureActive()
                        zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
                    }
                    // Only fixed names, bounded reads, and allowlisted structured lines from older writers.
                    val directory = runCatching { File(context.filesDir, "diagnostics") }.getOrNull()
                    for (name in if (directory == null) emptyList() else FILES) {
                        val file = File(directory, name)
                        val safe = try {
                            if (!file.isFile || file.canonicalFile.parentFile != directory?.canonicalFile) continue
                            file.inputStream().use { it.readNBytesCompat(MAX_FILE_BYTES) }
                            .toString(Charsets.US_ASCII).lineSequence().filter { line ->
                                val valid = STRUCTURED_LINE.matches(line) && (line.substringBefore(" | ").toLongOrNull() ?: 0) >= cutoff
                                if (!valid && line.isNotBlank()) dropped++
                                valid
                            }.joinToString("\n", postfix = "\n").toByteArray(Charsets.US_ASCII)
                        } catch (_: Exception) { dropped++; continue }
                        entry("logs/$name", safe)
                    }
                    val recordedFailure = failure ?: StartupFailureStore(context).lastFailure()
                    entry("failure.json", (recordedFailure?.toJson() ?: JSONObject()).toString(2).toByteArray())
                    entry("catalog.json", diagnosticCatalog().toString(2).toByteArray())
                    entry("device.json", JSONObject().apply {
                        put("format", "zidonghua.diagnostics"); put("formatVersion", 3); put("createdAtMs", System.currentTimeMillis())
                        put("recoveryMode", true); put("omittedLogLines", dropped)
                        put("app", JSONObject().apply {
                            val installed = context.packageManager.getPackageInfo(context.packageName, 0)
                            put("package", context.packageName); put("version", installed.versionName)
                            @Suppress("DEPRECATION")
                            val code = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
                            put("versionCode", code); put("apkSha256", DiagnosticsRepository.installedApkSha256(context.applicationInfo.sourceDir))
                        })
                        put("device", JSONObject().apply {
                            put("sdk", Build.VERSION.SDK_INT); put("android", Build.VERSION.RELEASE)
                            put("manufacturer", Build.MANUFACTURER); put("model", Build.MODEL)
                            put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
                        })
                    }.toString(2).toByteArray())
                    entry("README.txt", """
                        ZiDongHua recovery diagnostics / 恢复模式诊断
                        failure.json: fixed failure classification, time, exception type, bounded code frames and known missing database-upgrade version numbers. No exception messages, SQL or source paths.
                        The most recent record is retained after retry and may predate the currently installed APK. APP_BUILD events identify earlier builds.
                        logs/: bounded structured app diagnostics, read without opening the database or user settings. Missing/old-format lines are omitted.
                        device.json: current APK hash/version and basic Android/device specification. No unique device identifiers.
                        No scenes, parameter values, input text, screenshots, database, preferences, clipboard, app lists or full system logs are exported.
                        恢复页不会上传文件。请自行选择导出位置；文件未加密，分享前请查看。错误分类不是对真机根因的保证。
                    """.trimIndent().toByteArray())
                }
            }.toByteArray()
            currentCoroutineContext().ensureActive()
            val stream = checkNotNull(context.contentResolver.openOutputStream(uri, "wt"))
            stream.use { output ->
                var offset = 0
                while (offset < bytes.size) {
                    currentCoroutineContext().ensureActive()
                    val count = minOf(8192, bytes.size - offset); output.write(bytes, offset, count); offset += count
                }
            }
        } catch (failure: Exception) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            throw failure
        }
    }

    companion object {
        private const val MAX_FILE_BYTES = 256 * 1024
        private val FILES = listOf("events-2.log", "events-1.log", "events-0.log", "latest-crash.log", "runtime-state.log", "runtime-previous.log", "log-status.log")
        internal val STRUCTURED_LINE = Regex("[0-9]+ \\| [A-Z_]+(?: \\| (?:[A-Z_0-9]+=-?[0-9]+|error=[A-Za-z_$][A-Za-z0-9_.$<>-]{0,180}|at=[A-Za-z_$][A-Za-z0-9_.$<>-]{0,360}:-?[0-9]{1,10}))*")
    }
}
