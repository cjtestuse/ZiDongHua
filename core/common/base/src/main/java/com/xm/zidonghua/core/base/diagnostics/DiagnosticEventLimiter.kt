package com.xm.zidonghua.core.base.diagnostics

/** Low-level failure callbacks can repeat every frame. Preserve new failures, count duplicates. */
internal class DiagnosticEventLimiter(private val nowNs: () -> Long = System::nanoTime) {
    private data class Key(val event: DiagnosticEvent, val run: Long, val rule: Long, val action: Long,
                           val condition: Long, val reason: Long, val type: Class<*>?)
    private val last = LinkedHashMap<Key, Long>()
    private val suppressed = linkedMapOf<DiagnosticEvent, Long>()
    private val limited = setOf(DiagnosticEvent.ACTION_FAILED, DiagnosticEvent.DETECTION_FAILED,
        DiagnosticEvent.STORAGE_FAILED, DiagnosticEvent.SHIZUKU_INPUT_FAILED)

    @Synchronized fun allow(event: DiagnosticEvent, metrics: Map<DiagnosticMetric, Long>, failure: Throwable?): Boolean {
        if (event !in limited) return true
        val key = Key(event, metrics[DiagnosticMetric.RUN] ?: 0, metrics[DiagnosticMetric.RULE] ?: -1,
            metrics[DiagnosticMetric.ACTION] ?: -1, metrics[DiagnosticMetric.CONDITION] ?: -1,
            metrics[DiagnosticMetric.REASON] ?: 0, failure?.javaClass)
        val now = nowNs()
        if (last[key]?.let { now - it < 60_000_000_000L } == true) {
            suppressed[event] = (suppressed[event] ?: 0) + 1
            return false
        }
        if (key !in last && last.size == 128) last.remove(last.keys.first())
        last[key] = now
        return true
    }
    @Synchronized fun snapshot(): ByteArray = suppressed.entries.joinToString("") {
        "${System.currentTimeMillis()} | LOG_ENTRIES_DROPPED | REASON=2 | KIND=${it.key.ordinal} | SUPPRESSED=${it.value}\n"
    }.toByteArray(Charsets.US_ASCII)
    @Synchronized fun clear() { last.clear(); suppressed.clear() }
}
