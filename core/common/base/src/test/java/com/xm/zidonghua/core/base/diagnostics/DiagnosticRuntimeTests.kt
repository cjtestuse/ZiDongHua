package com.xm.zidonghua.core.base.diagnostics

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DiagnosticRuntimeTests {
    private var nano = 0L
    private var id = 100L
    private val events = mutableListOf<Pair<DiagnosticEvent, Map<DiagnosticMetric, Long>>>()
    private val runtime = DiagnosticRuntime({ event, values, _ -> events += event to values }, { ++id }, { nano }, { 1234L })

    @Test fun `large rule sets cannot reset detail sampling by evicting their statistics keys`() {
        repeat(5000) { index ->
            runtime.begin(DiagnosticOperation.CONDITION,emptyMap(),true,DiagnosticContext(run=42,rule=index))
                .finish(DiagnosticOutcome.UNMET)
        }
        assertEquals(64,events.count {it.first==DiagnosticEvent.OPERATION_STARTED})
        assertEquals(64,events.count {it.first==DiagnosticEvent.OPERATION_FINISHED})
        assertTrue(runtime.snapshot().decodeToString().contains("OPERATION_TOTALS"))
        nano+=1_000_000_000L
        runtime.begin(DiagnosticOperation.CONDITION,emptyMap(),true,DiagnosticContext(run=42,rule=5001)).finish()
        assertEquals(65,events.count {it.first==DiagnosticEvent.OPERATION_STARTED})
    }

    @Test fun `detail saturation never hides a failure cancellation or explicit user command`() {
        repeat(1000) { runtime.begin(DiagnosticOperation.CONDITION,emptyMap(),true,DiagnosticContext(rule=it)).finish() }
        events.clear()
        runtime.begin(DiagnosticOperation.ACTION,emptyMap(),true,DiagnosticContext(rule=2000))
            .finish(DiagnosticOutcome.FAILED,DiagnosticReason.SYSTEM_REJECTED)
        runtime.begin(DiagnosticOperation.ACTION,emptyMap(),true,DiagnosticContext(rule=2001))
            .finish(DiagnosticOutcome.CANCELLED)
        runtime.begin(DiagnosticOperation.UI_ACTION,emptyMap(),false,DiagnosticContext()).finish()
        assertEquals(listOf(2L,3L,0L),events.filter {it.first==DiagnosticEvent.OPERATION_FINISHED}.map {it.second[DiagnosticMetric.OUTCOME]})
        assertEquals(1,events.count {it.first==DiagnosticEvent.OPERATION_STARTED})
    }

    @Test fun `ten thousand repeated operations retain exact totals without ten thousand log entries`() {
        repeat(10_000) { runtime.begin(DiagnosticOperation.CONDITION, emptyMap(), true, DiagnosticContext(run = 42)).finish(DiagnosticOutcome.UNMET) }
        assertEquals(2, events.size)
        val state = runtime.snapshot().decodeToString()
        assertTrue(state.contains("TOTAL=10000")); assertTrue(state.contains("SUPPRESSED=9999")); assertTrue(state.contains("UNMET=10000"))
    }

    @Test fun `first newly fulfilled result and first failure are recorded even inside the sampling interval`() {
        fun complete(outcome: DiagnosticOutcome, reason: DiagnosticReason = DiagnosticReason.NONE) =
            runtime.begin(DiagnosticOperation.CONDITION, emptyMap(), true, DiagnosticContext(run = 42)).finish(outcome, reason)
        complete(DiagnosticOutcome.UNMET); complete(DiagnosticOutcome.FULFILLED)
        complete(DiagnosticOutcome.REJECTED, DiagnosticReason.DETECTOR_UNAVAILABLE)
        complete(DiagnosticOutcome.REJECTED, DiagnosticReason.REFERENCE_IMAGE_MISSING)
        val ends = events.filter { it.first == DiagnosticEvent.OPERATION_FINISHED }.map { it.second }
        assertEquals(listOf(6L, 5L, 1L, 1L), ends.map { it[DiagnosticMetric.OUTCOME] })
        assertEquals(DiagnosticReason.REFERENCE_IMAGE_MISSING.code, ends.last()[DiagnosticMetric.REASON])
    }

    @Test fun `repeated standalone layout updates are sampled although every attempt has a fresh trace`() {
        repeat(1000) { runtime.begin(DiagnosticOperation.OVERLAY_WINDOW, emptyMap(), true, DiagnosticContext()).finish() }
        assertEquals(2, events.size)
    }

    @Test fun `a long running operation reports phase and monotonic age and finishes exactly once`() {
        val span = runtime.begin(DiagnosticOperation.ACTION, emptyMap(), true, DiagnosticContext(run = 42, step = 7))
        span.phase(DiagnosticPhase.WAITING_FOR_FRAME); nano += 9_000_000_000
        val active = runtime.snapshot().decodeToString()
        assertTrue(active.contains("OPERATION_ACTIVE")); assertTrue(active.contains("STEP=7")); assertTrue(active.contains("AGE_MS=9000"))
        span.finish(DiagnosticOutcome.CANCELLED); span.finish()
        assertEquals(1, events.count { it.first == DiagnosticEvent.OPERATION_FINISHED })
        assertEquals(0, runtime.activeCount())
    }

    @Test fun `an elapsed sampling interval permits fresh progress and counters remain cumulative`() {
        repeat(2) { runtime.begin(DiagnosticOperation.GESTURE, emptyMap(), true, DiagnosticContext(run = 42)).finish(); nano += 61_000_000_000 }
        assertEquals(2, events.count { it.first == DiagnosticEvent.OPERATION_STARTED })
        assertTrue(runtime.snapshot().decodeToString().contains("TOTAL=2"))
    }

    @Test fun `bounds hold when keys are evicted while their spans are still active`() {
        val spans = (1..400).map { runtime.begin(DiagnosticOperation.ACTION, emptyMap(), true, DiagnosticContext(run = it.toLong())) }
        assertEquals(64, runtime.activeCount())
        spans.forEach { it.finish() }
        val text = runtime.snapshot().decodeToString()
        assertTrue(text.toByteArray().size <= 64 * 1024)
        assertTrue(text.lineSequence().count { it.contains("OPERATION_TOTALS") } <= 129)
        assertEquals(0, runtime.activeCount())
    }

    @Test fun `sampling never suppresses caller cancellation or the first new exception class`() {
        repeat(100) { runtime.begin(DiagnosticOperation.GESTURE, emptyMap(), true, DiagnosticContext(run = 42))
            .finish(DiagnosticOutcome.CANCELLED, DiagnosticReason.USER_OR_CALLER_CANCELLED) }
        assertEquals(100, events.count { it.first == DiagnosticEvent.OPERATION_FINISHED })
        events.clear()
        runtime.begin(DiagnosticOperation.GESTURE, emptyMap(), true, DiagnosticContext(run = 42))
            .finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, IllegalStateException("private payload"))
        runtime.begin(DiagnosticOperation.GESTURE, emptyMap(), true, DiagnosticContext(run = 42))
            .finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, SecurityException("private payload"))
        assertEquals(2, events.count { it.first == DiagnosticEvent.OPERATION_FINISHED })
        assertFalse(runtime.snapshot().decodeToString().contains("private payload"))
    }

    @Test fun `correlation crosses dispatcher switches and restores the caller context`() = runTest {
        val before = DiagnosticLog.context
        DiagnosticLog.trace(DiagnosticOperation.SCENARIO_RUN, sampled = false) { parent ->
            withContext(Dispatchers.Default) {
                assertEquals(parent.context, DiagnosticLog.context)
                DiagnosticLog.traceSync(DiagnosticOperation.GESTURE) { child ->
                    assertEquals(parent.context.run, child.context.run)
                    assertEquals(parent.context.trace, child.metrics[DiagnosticMetric.PARENT])
                }
            }
            assertEquals(parent.context, DiagnosticLog.context)
        }
        assertEquals(before, DiagnosticLog.context)
    }

    @Test fun `cancelled and failed blocks release their active spans and preserve their exceptions`() = runTest {
        val before = DiagnosticLog.activeCount()
        try { DiagnosticLog.trace(DiagnosticOperation.ACTION) { throw CancellationException("private.cancel") } }
        catch (_: CancellationException) { }
        val failure = IllegalStateException("private.payload")
        try { DiagnosticLog.traceSync(DiagnosticOperation.SCENARIO_SAVE) { throw failure }; fail() }
        catch (actual: IllegalStateException) { assertSame(failure, actual) }
        assertEquals(before, DiagnosticLog.activeCount())
    }

    @Test fun `code catalog accepts code classes rather than arbitrary runtime values`() {
        val key = runtime.codeOwner(DiagnosticRuntimeTests::class.java)
        assertEquals(DiagnosticRuntimeTests::class.java.name, runtime.codeOwners()[key])
        runtime.clearCompleted(); assertTrue(runtime.codeOwners().isEmpty())
    }

    @Test fun `provided mode and positions become inherited context instead of being overwritten by defaults`() {
        val span = runtime.begin(DiagnosticOperation.RECORDING, mapOf(DiagnosticMetric.MODE to 1L,
            DiagnosticMetric.RULE to 2L, DiagnosticMetric.ACTION to 3L, DiagnosticMetric.STEP to 4L), false, DiagnosticContext())
        assertEquals(1, span.context.mode); assertEquals(2, span.context.rule)
        assertEquals(3, span.context.action); assertEquals(4, span.context.step)
        assertEquals(1L, events.last().second[DiagnosticMetric.MODE])
        span.finish()
    }
}
