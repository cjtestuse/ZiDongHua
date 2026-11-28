package com.xm.zidonghua.core.base.diagnostics

import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DiagnosticReliabilityTests {
    @Test fun `a low level error storm is bounded but preserves new failure types and exact suppression counts`() {
        var now = 0L
        val limiter = DiagnosticEventLimiter { now }
        val values = mapOf(DiagnosticMetric.RUN to 1L, DiagnosticMetric.ACTION to 2L)
        assertTrue(limiter.allow(DiagnosticEvent.DETECTION_FAILED, values, IllegalStateException()))
        repeat(10000) { assertFalse(limiter.allow(DiagnosticEvent.DETECTION_FAILED, values, IllegalStateException())) }
        assertTrue(limiter.snapshot().decodeToString().contains("SUPPRESSED=10000"))
        assertTrue(limiter.allow(DiagnosticEvent.DETECTION_FAILED, values, SecurityException()))
        now += 61_000_000_000
        assertTrue(limiter.allow(DiagnosticEvent.DETECTION_FAILED, values, IllegalStateException()))
        limiter.clear(); assertTrue(limiter.snapshot().isEmpty())
    }

    @Test fun `normal progress cannot evict a queued failure before the writer flushes`() = runTest {
        val dir = kotlin.io.path.createTempDirectory("diagnostic-priority-").toFile()
        val store = DiagnosticStore(dir, StandardTestDispatcher(testScheduler), queueCapacity = 4)
        try {
            store.record(DiagnosticEvent.SESSION_FAILED, mapOf(DiagnosticMetric.REASON to 91), null)
            repeat(100) { store.record(DiagnosticEvent.OPERATION_STARTED, mapOf(DiagnosticMetric.INDEX to it.toLong()), null) }
            val logs = store.snapshot().joinToString { it.bytes.decodeToString() }
            assertTrue(logs.contains("SESSION_FAILED | REASON=91"))
            assertTrue(logs.contains("INDEX=99"))
            assertTrue(logs.contains("LOG_ENTRIES_DROPPED"))
        } finally { store.close(); dir.deleteRecursively() }
    }

    @Test fun `a broken private log directory still exports a bounded memory checkpoint`() = runTest {
        val file = File.createTempFile("diagnostic-broken-", ".tmp")
        val store = DiagnosticStore(file, StandardTestDispatcher(testScheduler))
        val field = DiagnosticLog::class.java.getDeclaredField("store").apply { isAccessible = true }
        val old = field.get(null)
        try {
            field.set(null, store)
            val attachments = DiagnosticLog.snapshot().associate { it.name to it.bytes.decodeToString() }
            assertTrue(attachments.containsKey("runtime-state.log"))
            assertTrue(attachments.getValue("log-status.log").contains("LOG_STORAGE_FAILED"))
            assertFalse(attachments.values.any { it.contains(file.path) })
        } finally { field.set(null, old); store.close(); file.delete() }
    }
}
