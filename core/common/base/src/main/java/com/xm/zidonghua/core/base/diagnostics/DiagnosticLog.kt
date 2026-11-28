package com.xm.zidonghua.core.base.diagnostics

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Only fixed event codes and numeric metrics are accepted; automation content has no logging API. */
enum class DiagnosticEvent {
    APP_STARTED, UNCAUGHT_EXCEPTION, SERVICE_CONNECTED, SERVICE_DISCONNECTED,
    SESSION_STARTED, SESSION_STOPPED, SESSION_FAILED,
    RULE_STARTED, RULE_STOPPED, RULE_DEBUG_STARTED, RULE_DEBUG_FAILED, RECORDING_STARTED, RECORDING_STOPPED, RECORDING_FAILED,
    PROJECTION_STARTED, PROJECTION_STOPPED, PROJECTION_FAILED,
    SHIZUKU_CHECK_STARTED, SHIZUKU_CHECK_PASSED, SHIZUKU_CHECK_FAILED, SHIZUKU_INPUT_FAILED,
    BACKUP_EXPORT_STARTED, BACKUP_IMPORT_STARTED, BACKUP_COMPLETED, BACKUP_FAILED,
    ACTIVITY_START_REQUESTED, ACTIVITY_START_DISPATCHED,
    LAUNCH_ACTION_ENTERED, LAUNCH_RULE_GATE, LAUNCH_MAPPING_FAILED, LAUNCH_PREFLIGHT,
    LAUNCH_WINDOW_SAMPLE, LAUNCH_FINISHED, RULE_START_SKIPPED,
    ACTION_FAILED, DETECTION_FAILED, STORAGE_FAILED, DIAGNOSTIC_EXPORT_STARTED, DIAGNOSTIC_EXPORT_COMPLETED,
    DIAGNOSTIC_EXPORT_FAILED, LOG_ENTRIES_DROPPED,
    OPERATION_STARTED, OPERATION_FINISHED, OPERATION_PHASE, OPERATION_ACTIVE, OPERATION_TOTALS,
    UI_STATE, PERMISSION_STATE, HEALTH_SAMPLE, MAIN_THREAD_STALLED, MAIN_THREAD_RECOVERED,
    MEMORY_PRESSURE, LOG_STORAGE_FAILED,
    STOP_REQUESTED,
    APP_BUILD, LAUNCH_DISPATCH_ATTEMPT, UI_TOUCH, ACCESSIBILITY_STATE,
    SCENE_ROUND_COMPLETED,
    TIMING_ANALYZED, TIMING_EDITED, TIMING_ANALYSIS_FAILED, TIMING_REVIEW_USED,
}

enum class DiagnosticMetric { MODE, COUNT, INDEX, DURATION_MS, REASON, DROPPED,
    TRACE, RUN, RULE, ACTION, FLAGS, CONFIG_FLAGS, TARGET_TOKEN, TARGET_VERSION, TARGET_STATE,
    SERVICE, SERVICE_FLAGS, OVERLAY, INTERACTIVE, OBSERVATION, LOOKUP, ACTION_KIND, EXTRA_COUNT, ADVANCED,
    OPERATION, PARENT, KIND, CONDITION, STEP, OUTCOME, PHASE, TOTAL, SUCCEEDED, FAILED, CANCELLED,
    UNMET, SUPPRESSED, MAX_MS, OWNER, ERROR_CODE, HEAP_KB, PSS_KB, CPU_MS, BATTERY,
    THERMAL, FOREGROUND, ACTIVE, AGE_MS, WRITER_FAILURES, PROCESS, APK_HASH_0, APK_HASH_1, APK_HASH_2, APK_HASH_3,
    CHANNEL, MATCH_SCORE_BP, THRESHOLD_PERCENT }

data class DiagnosticAttachment(val name: String, val bytes: ByteArray)

object DiagnosticLog {
    private val ids = java.util.concurrent.atomic.AtomicLong(java.security.SecureRandom().nextLong().ushr(2))
    /** Ephemeral correlation only: no installation, account or device identifier. */
    fun nextId(): Long = ids.incrementAndGet()
    val processSession: Long = nextId()
    @Volatile private var store: DiagnosticStore? = null
    internal val runtime = DiagnosticRuntime(::record, ::nextId)
    private val limiter = DiagnosticEventLimiter()
    private fun checkpointBytes() = runtime.snapshot() + limiter.snapshot()

    @Synchronized fun initialize(filesDir: File) {
        if (store == null) store = DiagnosticStore(File(filesDir, "diagnostics"))
    }

    fun record(event: DiagnosticEvent, metrics: Map<DiagnosticMetric, Long> = emptyMap(), failure: Throwable? = null) {
        val current = context
        val correlated = mapOf(DiagnosticMetric.PROCESS to processSession) +
            (if (current.run != 0L) current.metrics() + metrics else metrics)
        if (!limiter.allow(event, correlated, failure)) return
        store?.record(event, correlated, failure)
        if (event == DiagnosticEvent.MAIN_THREAD_STALLED || (event == DiagnosticEvent.OPERATION_FINISHED &&
            metrics[DiagnosticMetric.OUTCOME] in listOf(DiagnosticOutcome.FAILED.code, DiagnosticOutcome.REJECTED.code, DiagnosticOutcome.CANCELLED.code)))
            store?.recordCheckpoint(checkpointBytes())
    }

    /** Called from the crash handler; never replaces or prevents Android's own handler. */
    fun recordUnhandled(failure: Throwable) {
        store?.let { it.recordCheckpoint(checkpointBytes()); it.recordUnhandled(failure) }
    }

    suspend fun snapshot(): List<DiagnosticAttachment> {
        val checkpoint = checkpointBytes()
        return try {
            store?.let { it.recordCheckpoint(checkpoint); it.snapshot() }
                ?: listOf(DiagnosticAttachment("runtime-state.log", checkpoint))
        } catch (failure: IOException) {
            // A broken local log directory must not prevent exporting the in-memory failure context.
            listOf(DiagnosticAttachment("runtime-state.log", checkpoint),
                DiagnosticAttachment("log-status.log", "0 | LOG_STORAGE_FAILED | REASON=1\n".toByteArray()))
        } catch (failure: SecurityException) {
            listOf(DiagnosticAttachment("runtime-state.log", checkpoint),
                DiagnosticAttachment("log-status.log", "0 | LOG_STORAGE_FAILED | REASON=2\n".toByteArray()))
        }
    }
    suspend fun clear() { runtime.clearCompleted(); limiter.clear(); store?.clear() }
    /** Called at low frequency while the app or an execution is active. */
    fun checkpoint() { store?.recordCheckpoint(checkpointBytes()) }
}

/** Bounded queue, serialized file IO, rolling files, and an age limit. No logcat access is needed. */
internal class DiagnosticStore(
    private val directory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val maxFileBytes: Int = 256 * 1024,
    private val maxFiles: Int = 3,
    private val retentionMs: Long = 7L * 24 * 60 * 60 * 1000,
    private val queueCapacity: Int = 128,
) : Closeable {
    private data class Entry(val time: Long, val line: ByteArray, val critical: Boolean = false)
    private val pending = ArrayDeque<Entry>()
    private val queueLock = Any()
    private val fileLock = ReentrantLock()
    private var dropped = 0L
    private val checkpoint = java.util.concurrent.atomic.AtomicReference<ByteArray?>()
    private val writerFailures = java.util.concurrent.atomic.AtomicLong()
    private var preservePreviousCheckpoint = true
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val worker = scope.launch {
        for (ignored in signal) {
            try { fileLock.withLock { flushLocked() } }
            catch (_: IOException) { writerFailures.incrementAndGet() }
            catch (_: SecurityException) { writerFailures.incrementAndGet() }
        }
    }

    init {
        require(maxFileBytes >= MAX_ENTRY_BYTES && maxFiles in 1..8 && retentionMs > 0 && queueCapacity > 0)
    }

    fun record(event: DiagnosticEvent, metrics: Map<DiagnosticMetric, Long>, failure: Throwable?) {
        val time = now()
        val critical = event.name.endsWith("_FAILED") || event == DiagnosticEvent.MAIN_THREAD_STALLED ||
            (event == DiagnosticEvent.OPERATION_FINISHED && metrics[DiagnosticMetric.OUTCOME] in
                listOf(DiagnosticOutcome.FAILED.code, DiagnosticOutcome.REJECTED.code))
        val entry = Entry(time, format(time, event, metrics, failure), critical)
        synchronized(queueLock) {
            if (pending.size == queueCapacity) {
                val replace = pending.indexOfFirst { !it.critical }
                if (replace >= 0) pending.removeAt(replace)
                else if (!entry.critical) { dropped++; return }
                else pending.removeFirst()
                dropped++
            }
            pending.addLast(entry)
        }
        signal.trySend(Unit)
    }

    fun recordCheckpoint(bytes: ByteArray) {
        checkpoint.set(bytes.copyOf(minOf(bytes.size, 64 * 1024)))
        signal.trySend(Unit)
    }

    suspend fun snapshot(): List<DiagnosticAttachment> = withContext(dispatcher) {
        fileLock.withLock {
            flushLocked()
            files().filter(File::isFile).map { file ->
                // Also bound reads if an interrupted/older writer left an oversized file.
                file.inputStream().use { DiagnosticAttachment(file.name, it.readBytesBounded(maxFileBytes)) }
            }
        }
    }

    suspend fun clear() = withContext(dispatcher) {
        fileLock.withLock {
            synchronized(queueLock) { pending.clear(); dropped = 0; checkpoint.set(null) }
            files().forEach { if (it.exists() && !it.delete()) throw IOException("Cannot clear diagnostic file") }
            val temporary = File(directory, "runtime-state.tmp")
            if (temporary.exists() && !temporary.delete()) throw IOException("Cannot clear diagnostic checkpoint")
        }
    }

    fun recordUnhandled(failure: Throwable) {
        try {
            val time = now()
            val entry = Entry(time, format(time, DiagnosticEvent.UNCAUGHT_EXCEPTION, emptyMap(), failure))
            if (fileLock.tryLock(150, TimeUnit.MILLISECONDS)) {
                try { flushLocked(); appendLocked(entry) } finally { fileLock.unlock() }
            } else {
                // A failed writer thread must not deadlock the uncaught-exception handler.
                ensureDirectory()
                File(directory, "latest-crash.log").writeBytes(entry.line)
            }
        } catch (_: Exception) { /* The original crash handler must always run. */ }
    }

    private fun flushLocked() {
        pruneLocked()
        if (preservePreviousCheckpoint) {
            val previous = File(directory, "runtime-state.log")
            if (previous.isFile && !previous.renameTo(File(directory, "runtime-previous.log")))
                throw IOException("Cannot retain previous diagnostic checkpoint")
            preservePreviousCheckpoint = false
        }
        checkpoint.getAndSet(null)?.let { bytes ->
            try {
            ensureDirectory()
            val temporary = File(directory, "runtime-state.tmp")
            temporary.writeBytes(bytes)
            if (!temporary.renameTo(File(directory, "runtime-state.log"))) throw IOException("Cannot save diagnostic checkpoint")
            } catch (failure: Exception) { checkpoint.compareAndSet(null, bytes); throw failure }
        }
        val batch = synchronized(queueLock) {
            buildList {
                if (dropped > 0) {
                    val time = now()
                    add(Entry(time, format(time, DiagnosticEvent.LOG_ENTRIES_DROPPED,
                        mapOf(DiagnosticMetric.DROPPED to dropped), null)))
                    dropped = 0
                }
                val failures = writerFailures.getAndSet(0)
                if (failures > 0) {
                    val time = now()
                    add(Entry(time, format(time, DiagnosticEvent.LOG_STORAGE_FAILED,
                        mapOf(DiagnosticMetric.WRITER_FAILURES to failures), null)))
                }
                addAll(pending)
                pending.clear()
            }
        }
        val cutoff = now() - retentionMs
        for (entry in batch) if (entry.time >= cutoff) appendLocked(entry)
    }

    private fun appendLocked(entry: Entry) {
        ensureDirectory()
        var file = eventFile(0)
        if (file.length() + entry.line.size > maxFileBytes) {
            val oldest = eventFile(maxFiles - 1)
            if (oldest.exists() && !oldest.delete()) throw IOException("Cannot rotate diagnostic file")
            for (index in maxFiles - 2 downTo 0) {
                val source = eventFile(index)
                if (source.exists() && !source.renameTo(eventFile(index + 1))) throw IOException("Cannot rotate diagnostic file")
            }
            file = eventFile(0)
        }
        val oldestTime = if (file.exists()) minOf(file.lastModified(), entry.time) else entry.time
        file.appendBytes(entry.line)
        file.setLastModified(oldestTime)
    }

    private fun pruneLocked() {
        val cutoff = now() - retentionMs
        files().filter(File::isFile).forEach { file ->
            val prefix = file.inputStream().use { String(it.readBytesBounded(32), Charsets.US_ASCII) }
            val firstTime = prefix.substringBefore(" | ").toLongOrNull()
            if (firstTime == null || firstTime < cutoff || file.lastModified() < cutoff || file.length() > maxFileBytes) {
                val retained = file.inputStream().use { String(it.readBytesBounded(maxFileBytes), Charsets.US_ASCII) }
                    .lineSequence().filter { line ->
                        val time = line.substringBefore(" | ").toLongOrNull()
                        time != null && time >= cutoff
                    }.joinToString("\n", postfix = "\n")
                if (retained.isBlank()) {
                    if (!file.delete()) throw IOException("Cannot expire diagnostic file")
                } else {
                    file.writeText(retained, Charsets.US_ASCII)
                    file.setLastModified(retained.lineSequence().mapNotNull { it.substringBefore(" | ").toLongOrNull() }.minOrNull() ?: now())
                }
            }
        }
    }

    private fun ensureDirectory() {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create diagnostic directory")
    }

    private fun eventFile(index: Int) = File(directory, "events-$index.log")
    private fun files(): List<File> = (maxFiles - 1 downTo 0).map(::eventFile) +
        listOf(File(directory, "latest-crash.log"), File(directory, "runtime-state.log"), File(directory, "runtime-previous.log"))

    override fun close() { signal.close(); scope.cancel() }

    companion object {
        private const val MAX_ENTRY_BYTES = 2048
        private val code = Regex("[A-Za-z_$][A-Za-z0-9_.$<>-]{0,160}")
        private fun format(time: Long, event: DiagnosticEvent, metrics: Map<DiagnosticMetric, Long>, error: Throwable?): ByteArray {
            val text = buildString {
                append(time).append(" | ").append(event.name)
                metrics.entries.sortedBy { it.key.ordinal }.forEach { (key, value) ->
                    append(" | ").append(key.name).append('=').append(value)
                }
                if (error != null) {
                    // Deliberately exclude messages, toString(), suppressed data, and absolute paths.
                    var cause: Throwable? = error
                    repeat(3) {
                        val current = cause ?: return@repeat
                        append(" | error=").append(current.javaClass.name.takeIf(code::matches) ?: "Throwable")
                        current.stackTrace.take(5).forEach { frame ->
                            val owner = frame.className.takeIf(code::matches) ?: return@forEach
                            val method = frame.methodName.takeIf(code::matches) ?: return@forEach
                            append(" | at=").append(owner).append('.').append(method).append(':').append(frame.lineNumber)
                        }
                        cause = current.cause.takeUnless { it === current }
                    }
                }
            }
            return (text.take(MAX_ENTRY_BYTES - 1) + "\n").toByteArray(Charsets.US_ASCII)
        }

        private fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var remaining = limit
            while (remaining > 0) {
                val count = read(buffer, 0, minOf(buffer.size, remaining))
                if (count < 0) break
                output.write(buffer, 0, count); remaining -= count
            }
            return output.toByteArray()
        }
    }
}
