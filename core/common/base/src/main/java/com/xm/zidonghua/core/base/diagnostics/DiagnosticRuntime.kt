package com.xm.zidonghua.core.base.diagnostics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Stable codes. Only code-defined types and numeric state cross the diagnostic boundary. */
enum class DiagnosticOperation(val code: Long) {
    PROJECTION(5),
    SCENARIO_RUN(10), RULE(11), CONDITION(12), ACTION(13), RULE_DEBUG(14),
    EXECUTION_START(15), NATIVE_PREPARE(16),
    RECORDING(30), RECORDING_CAPTURE(31), SHIZUKU_CHECK(33),
    SHIZUKU_CONNECT(34), SHIZUKU_CAPTURE(35), SHIZUKU_REPLAY(36),
    GESTURE(40), TOUCH_REPLAY(41), SYSTEM_ACTION(42), TEXT_INPUT(43), BROADCAST(44),
    NOTIFICATION(45), NOTIFICATION_DELIVERY(46), NAVIGATION_WAIT(47),
    SERVICE_NOTIFICATION(48),
    SCENARIO_CREATE(50), SCENARIO_SAVE(51), SCENARIO_COPY(52), SCENARIO_DELETE(53), SCENARIO_LOAD(54),
    GROUP_EDIT(60), BACKUP_EXPORT(61), BACKUP_IMPORT(62), MODEL_PREPARE(63), MODEL_LOAD(64), SETTINGS_CHANGE(65), MODEL_IMPORT(66), MODEL_REMOVE(67),
    OVERLAY_NAVIGATION(70), OVERLAY_WINDOW(71), SCREEN_ROTATION(72), FRAME_CAPTURE(73), UI_ACTION(74),
    OVERLAY_LAYOUT(75), UI_FRAME_HANDOFF(76),
    DIAGNOSTIC_EXPORT(80), DIAGNOSTIC_CLEAR(81),
}

enum class DiagnosticOutcome(val code: Long) {
    COMPLETED(0), REJECTED(1), FAILED(2), CANCELLED(3), SKIPPED(4), FULFILLED(5), UNMET(6), DISPATCHED(7),
}

/** Expected domain failures can expose a fixed reason/code without exposing their message or parameters. */
interface DiagnosticFailure {
    val diagnosticReason: DiagnosticReason
    val diagnosticCode: Long
}

enum class DiagnosticReason(val code: Long) {
    NONE(0), EXCEPTION(1), USER_OR_CALLER_CANCELLED(2), SERVICE_UNAVAILABLE(3), PERMISSION_DENIED(4),
    SYSTEM_REJECTED(5), CALLBACK_CANCELLED(6), TIMEOUT(7), INVALID_CONFIGURATION(8), MISSING_RESOURCE(9),
    NO_FOCUSED_EDITOR(10), TEXT_WRITE_REJECTED(11), TEXT_COMMIT_REJECTED(12), CLIPBOARD_FALLBACK(13),
    CHANNEL_BLOCKED(14), UNSUPPORTED(15), BUSY(16), STALE_SESSION(17), CONDITIONS_UNMET(18),
    DETECTOR_UNAVAILABLE(19), REFERENCE_IMAGE_MISSING(20), SCALING_UNAVAILABLE(21), COUNTER_MISSING(22),
    TIMER_NOT_ARMED(23), TIMER_NOT_DUE(24), BROADCAST_NOT_RECEIVED(25), NO_CLICK_POSITION(26),
    DISPLAY_CHANGED(27), FRAME_UNAVAILABLE(28), NOT_FOUND(29), LIMIT_REACHED(30), COOLDOWN(31), DISABLED(32),
    ALL_RULES_COMPLETE(33), DURATION_LIMIT(34), PROJECTION_LOST(35), SERVICE_DISCONNECTED(36), INPUT_TIMEOUT(37),
    TARGET_NOT_OBSERVED(38), NAVIGATION_NOT_SETTLED(39), UI_NOT_READY(40),
}

enum class DiagnosticPhase(val code: Long) {
    PREPARING(0), WAITING_FOR_USER(1), EXECUTING(2), WAITING_FOR_FRAME(3),
    WAITING_FOR_CALLBACK(4), SAVING(5), CLEANING_UP(6), PAUSED(7), RETRYING(8), WAITING_FOR_INPUT_STATE(9),
}

enum class DiagnosticKind(val code: Long) {
    CLICK(100), SWIPE(101), PAUSE(102), APP_CALL(103), BROADCAST(104), TOGGLE_RULE(105),
    CHANGE_COUNTER(106), NOTIFICATION(107), SYSTEM_ACTION(108), SET_TEXT(109), TOUCH(111), WAIT_CONDITION(112), CONDITIONAL_GROUP(113), RUN_SCENE(114),
    IMAGE(200), COLOR(201), TEXT(202), NUMBER(203), COUNTER(204), TIMER(205), CRON(206), BROADCAST_CONDITION(207),
    TOUCH_STEP(300),
}

data class DiagnosticContext(
    val run: Long = 0, val trace: Long = 0, val rule: Int = -1, val action: Int = -1,
    val condition: Int = -1, val step: Int = -1, val mode: Int = 0,
) {
    fun metrics(): Map<DiagnosticMetric, Long> = mapOf(
        DiagnosticMetric.RUN to run, DiagnosticMetric.TRACE to trace, DiagnosticMetric.RULE to rule.toLong(),
        DiagnosticMetric.ACTION to action.toLong(), DiagnosticMetric.CONDITION to condition.toLong(),
        DiagnosticMetric.STEP to step.toLong(), DiagnosticMetric.MODE to mode.toLong(),
    )
}

private val currentDiagnosticContext = ThreadLocal<DiagnosticContext?>()
val DiagnosticLog.context: DiagnosticContext get() = currentDiagnosticContext.get() ?: DiagnosticContext()

class DiagnosticContextElement(val value: DiagnosticContext) : ThreadContextElement<DiagnosticContext?>,
    AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<DiagnosticContextElement>
    override fun updateThreadContext(context: CoroutineContext): DiagnosticContext? = currentDiagnosticContext.get().also {
        currentDiagnosticContext.set(value)
    }
    override fun restoreThreadContext(context: CoroutineContext, oldState: DiagnosticContext?) {
        if (oldState == null) currentDiagnosticContext.remove() else currentDiagnosticContext.set(oldState)
    }
}

class DiagnosticSpan internal constructor(
    internal val owner: DiagnosticRuntime, val operation: DiagnosticOperation, val context: DiagnosticContext,
    internal val metrics: Map<DiagnosticMetric, Long>, internal val startedNs: Long, internal val sampled: Boolean,
    internal val logged: Boolean,
    internal val statisticsRun: Long,
) {
    @Volatile var outcome: DiagnosticOutcome = DiagnosticOutcome.COMPLETED
        private set
    @Volatile var reason: DiagnosticReason = DiagnosticReason.NONE
        private set
    internal val finished = AtomicBoolean(false)
    @Volatile internal var phase = DiagnosticPhase.PREPARING
    fun phase(value: DiagnosticPhase) { phase = value; owner.phase(this, value) }
    fun finish(outcome: DiagnosticOutcome = DiagnosticOutcome.COMPLETED, reason: DiagnosticReason = DiagnosticReason.NONE,
               failure: Throwable? = null, metrics: Map<DiagnosticMetric, Long> = emptyMap()) {
        if (finished.compareAndSet(false, true)) {
            this.outcome = outcome; this.reason = reason
            owner.finish(this, outcome, reason, failure, metrics)
        }
    }
}

fun DiagnosticLog.begin(operation: DiagnosticOperation, metrics: Map<DiagnosticMetric, Long> = emptyMap(),
                        sampled: Boolean = true, parent: DiagnosticContext = context): DiagnosticSpan =
    runtime.begin(operation, metrics, sampled, parent)

suspend fun <T> DiagnosticLog.trace(operation: DiagnosticOperation, metrics: Map<DiagnosticMetric, Long> = emptyMap(),
    sampled: Boolean = true, parent: DiagnosticContext = context, block: suspend (DiagnosticSpan) -> T): T {
    val span = begin(operation, metrics, sampled, parent)
    return try {
        withContext(DiagnosticContextElement(span.context)) { span.phase(DiagnosticPhase.EXECUTING); block(span) }.also { span.finish() }
    } catch (cancelled: CancellationException) {
        span.finish(DiagnosticOutcome.CANCELLED, DiagnosticReason.USER_OR_CALLER_CANCELLED); throw cancelled
    } catch (failure: Exception) {
        span.recordFailure(failure); throw failure
    }
}

fun <T> DiagnosticLog.traceSync(operation: DiagnosticOperation, metrics: Map<DiagnosticMetric, Long> = emptyMap(),
    sampled: Boolean = true, parent: DiagnosticContext = context, block: (DiagnosticSpan) -> T): T {
    val span = begin(operation, metrics, sampled, parent)
    val previous = currentDiagnosticContext.get()
    currentDiagnosticContext.set(span.context)
    return try { span.phase(DiagnosticPhase.EXECUTING); block(span).also { span.finish() } }
    catch (cancelled: CancellationException) { span.finish(DiagnosticOutcome.CANCELLED, DiagnosticReason.USER_OR_CALLER_CANCELLED); throw cancelled }
    catch (failure: Exception) { span.recordFailure(failure); throw failure }
    finally { if (previous == null) currentDiagnosticContext.remove() else currentDiagnosticContext.set(previous) }
}

private fun DiagnosticSpan.recordFailure(failure: Exception) {
    val expected = failure as? DiagnosticFailure
    finish(if (expected == null) DiagnosticOutcome.FAILED else DiagnosticOutcome.REJECTED,
        expected?.diagnosticReason ?: DiagnosticReason.EXCEPTION, failure,
        if (expected == null) emptyMap() else mapOf(DiagnosticMetric.ERROR_CODE to expected.diagnosticCode))
}

/** Bound both memory cardinality and detailed log rate. Counts still include every observed operation. */
internal class DiagnosticRuntime(
    private val emit: (DiagnosticEvent, Map<DiagnosticMetric, Long>, Throwable?) -> Unit,
    private val nextId: () -> Long,
    private val monotonic: () -> Long = System::nanoTime,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private data class Key(val run: Long, val operation: DiagnosticOperation, val kind: Long, val rule: Int,
                           val action: Int, val condition: Int, val step: Int, val mode: Long, val owner: Long)
    private class Totals {
        var total = 0L; var succeeded = 0L; var failed = 0L; var cancelled = 0L; var unmet = 0L
        var suppressed = 0L; var maxMs = 0L; var lastLogNs = Long.MIN_VALUE; var lastFailureNs = Long.MIN_VALUE
        var lastReason: DiagnosticReason? = null
        var lastFailureType: Class<*>? = null
        val outcomesLogged = mutableMapOf<DiagnosticOutcome, Long>()
    }
    private val totals = LinkedHashMap<Key, Totals>()
    private val active = LinkedHashMap<Long, DiagnosticSpan>()
    private val owners = LinkedHashMap<Long, String>()
    private var evicted = 0L
    private var detailWindowNs = Long.MIN_VALUE
    private var detailsThisWindow = 0
    private var detailBudgetSuppressed = 0L
    // Per-key sampling alone resets whenever a large rule set evicts a statistics key.
    // Bound sampled detail across keys; explicit UI operations and failures remain observable.
    private fun allowSampledDetail(now: Long): Boolean {
        if (detailWindowNs == Long.MIN_VALUE || now - detailWindowNs >= 1_000_000_000L) {
            detailWindowNs = now; detailsThisWindow = 0
        }
        if (detailsThisWindow >= 64) { detailBudgetSuppressed++; return false }
        detailsThisWindow++
        return true
    }
    @Volatile var onActive: (() -> Unit)? = null
    private fun key(operation: DiagnosticOperation, metrics: Map<DiagnosticMetric, Long>, context: DiagnosticContext) =
        Key(context.run, operation, metrics[DiagnosticMetric.KIND] ?: 0, context.rule, context.action, context.condition,
            context.step, metrics[DiagnosticMetric.MODE] ?: context.mode.toLong(), metrics[DiagnosticMetric.OWNER] ?: 0)

    @Synchronized fun begin(operation: DiagnosticOperation, metrics: Map<DiagnosticMetric, Long>, sampled: Boolean, parent: DiagnosticContext): DiagnosticSpan {
        val now = monotonic(); val trace = nextId()
        val context = parent.copy(run = parent.run.takeIf { it != 0L } ?: trace, trace = trace,
            mode = metrics[DiagnosticMetric.MODE]?.toInt() ?: parent.mode,
            rule = metrics[DiagnosticMetric.RULE]?.toInt() ?: parent.rule,
            action = metrics[DiagnosticMetric.ACTION]?.toInt() ?: parent.action,
            condition = metrics[DiagnosticMetric.CONDITION]?.toInt() ?: parent.condition,
            step = metrics[DiagnosticMetric.STEP]?.toInt() ?: parent.step)
        val key = key(operation, metrics, context.copy(run = parent.run))
        if (key !in totals && totals.size >= 128) { totals.remove(totals.keys.first()); evicted++ }
        val stats = totals.getOrPut(key, ::Totals)
        val due = !sampled || stats.lastLogNs == Long.MIN_VALUE || now - stats.lastLogNs >= 60_000_000_000L
        val logged = due && (!sampled || allowSampledDetail(now))
        if (logged) stats.lastLogNs = now else stats.suppressed++
        val span = DiagnosticSpan(this, operation, context, metrics + (DiagnosticMetric.PARENT to parent.trace), now, sampled, logged, parent.run)
        val wasEmpty = active.isEmpty()
        if (active.size < 64) active[trace] = span else evicted++
        if (wasEmpty) onActive?.invoke()
        if (logged) emit(DiagnosticEvent.OPERATION_STARTED, span.metrics + context.metrics() +
            (DiagnosticMetric.OPERATION to operation.code), null)
        return span
    }

    @Synchronized fun phase(span: DiagnosticSpan, phase: DiagnosticPhase) {
        if (span.logged && !span.finished.get()) emit(DiagnosticEvent.OPERATION_PHASE,
            span.metrics + span.context.metrics() + mapOf(DiagnosticMetric.OPERATION to span.operation.code,
                DiagnosticMetric.PHASE to phase.code), null)
    }

    @Synchronized fun finish(span: DiagnosticSpan, outcome: DiagnosticOutcome, reason: DiagnosticReason,
                             failure: Throwable?, metrics: Map<DiagnosticMetric, Long>) {
        active.remove(span.context.trace)
        val key = key(span.operation, span.metrics, span.context.copy(run = span.statisticsRun))
        if (key !in totals && totals.size >= 128) { totals.remove(totals.keys.first()); evicted++ }
        val stats = totals.getOrPut(key, ::Totals)
        val elapsed = ((monotonic() - span.startedNs) / 1_000_000).coerceAtLeast(0)
        stats.total++; stats.maxMs = maxOf(stats.maxMs, elapsed)
        when (outcome) {
            DiagnosticOutcome.FAILED, DiagnosticOutcome.REJECTED -> stats.failed++
            DiagnosticOutcome.CANCELLED -> stats.cancelled++
            DiagnosticOutcome.UNMET, DiagnosticOutcome.SKIPPED -> stats.unmet++
            else -> stats.succeeded++
        }
        val failed = outcome == DiagnosticOutcome.FAILED || outcome == DiagnosticOutcome.REJECTED
        val now = monotonic()
        val firstFailure = failed && (stats.lastReason != reason || stats.lastFailureType != failure?.javaClass ||
            stats.lastFailureNs == Long.MIN_VALUE || now - stats.lastFailureNs >= 60_000_000_000L)
        if (failed) { stats.lastReason = reason; stats.lastFailureType = failure?.javaClass; if (firstFailure) stats.lastFailureNs = now }
        val firstOutcome = stats.outcomesLogged[outcome]?.let { now - it >= 60_000_000_000L } ?: true
        val changedOutcome = !span.logged && !firstFailure && outcome != DiagnosticOutcome.CANCELLED &&
            firstOutcome && (!span.sampled || allowSampledDetail(now))
        if (span.logged || firstFailure || changedOutcome || outcome == DiagnosticOutcome.CANCELLED) {
            stats.outcomesLogged[outcome] = now
            emit(DiagnosticEvent.OPERATION_FINISHED,
            span.metrics + span.context.metrics() + metrics + mapOf(DiagnosticMetric.OPERATION to span.operation.code,
                DiagnosticMetric.OUTCOME to outcome.code, DiagnosticMetric.REASON to reason.code,
                DiagnosticMetric.DURATION_MS to elapsed), failure)
        }
    }

    /** Only Class objects are accepted: these are code identities, never arbitrary runtime strings. */
    @Synchronized fun codeOwner(type: Class<*>): Long {
        val name = type.name.takeIf { it.matches(Regex("[A-Za-z_$][A-Za-z0-9_.$]{0,200}")) } ?: return 0
        val id = name.hashCode().toLong() and 0xffffffffL
        if (owners.size < 128) owners[id] = name
        return id
    }
    @Synchronized fun codeOwners(): Map<Long, String> = owners.toMap()
    @Synchronized fun activeCount(): Int = active.size
    @Synchronized fun current(trace: Long): DiagnosticSpan? = active[trace]
    @Synchronized fun clearCompleted() {
        totals.clear(); owners.clear(); evicted = 0
        detailWindowNs = Long.MIN_VALUE; detailsThisWindow = 0; detailBudgetSuppressed = 0
    }

    @Synchronized fun snapshot(): ByteArray {
        val now = monotonic(); val epoch = wallClock()
        fun line(event: DiagnosticEvent, metrics: Map<DiagnosticMetric, Long>) = "$epoch | ${event.name}" +
            (metrics + (DiagnosticMetric.PROCESS to DiagnosticLog.processSession)).entries.sortedBy { it.key.ordinal }
                .joinToString("") { " | ${it.key.name}=${it.value}" } + "\n"
        val text = buildString {
            append(line(DiagnosticEvent.OPERATION_TOTALS, mapOf(DiagnosticMetric.DROPPED to evicted,
                DiagnosticMetric.ACTIVE to active.size.toLong(), DiagnosticMetric.SUPPRESSED to detailBudgetSuppressed)))
            active.values.forEach { span -> append(line(DiagnosticEvent.OPERATION_ACTIVE,
                span.metrics + span.context.metrics() + mapOf(DiagnosticMetric.OPERATION to span.operation.code,
                    DiagnosticMetric.PHASE to span.phase.code, DiagnosticMetric.AGE_MS to ((now - span.startedNs) / 1_000_000).coerceAtLeast(0)))) }
            totals.forEach { (key, value) -> append(line(DiagnosticEvent.OPERATION_TOTALS, mapOf(
                DiagnosticMetric.RUN to key.run, DiagnosticMetric.OPERATION to key.operation.code, DiagnosticMetric.KIND to key.kind,
                DiagnosticMetric.MODE to key.mode, DiagnosticMetric.OWNER to key.owner,
                DiagnosticMetric.RULE to key.rule.toLong(), DiagnosticMetric.ACTION to key.action.toLong(),
                DiagnosticMetric.CONDITION to key.condition.toLong(), DiagnosticMetric.TOTAL to value.total,
                DiagnosticMetric.STEP to key.step.toLong(),
                DiagnosticMetric.SUCCEEDED to value.succeeded, DiagnosticMetric.FAILED to value.failed,
                DiagnosticMetric.CANCELLED to value.cancelled, DiagnosticMetric.UNMET to value.unmet,
                DiagnosticMetric.SUPPRESSED to value.suppressed, DiagnosticMetric.MAX_MS to value.maxMs,
                DiagnosticMetric.REASON to (value.lastReason?.code ?: 0)))) }
        }
        return text.toByteArray(Charsets.US_ASCII).let { if (it.size <= 64 * 1024) it else it.copyOf(64 * 1024) }
    }
}

fun DiagnosticLog.codeOwner(type: Class<*>): Long = runtime.codeOwner(type)
fun DiagnosticLog.codeOwners(): Map<Long, String> = runtime.codeOwners()
fun DiagnosticLog.activeCount(): Int = runtime.activeCount()
fun DiagnosticLog.onActive(listener: () -> Unit) { runtime.onActive = listener }
fun DiagnosticLog.completeCurrent(outcome: DiagnosticOutcome, reason: DiagnosticReason = DiagnosticReason.NONE,
                                  failure: Throwable? = null, metrics: Map<DiagnosticMetric, Long> = emptyMap()) {
    runtime.current(context.trace)?.finish(outcome, reason, failure, metrics)
}
