package com.xm.zidonghua.recording.ui

/** Idle time while capture is available; injected replay and manual editor time are excluded. */
internal fun recordedGapDuration(previousEnd: Long?, captureReady: Long, nextStart: Long, preserveTiming: Boolean = false): Long? {
    previousEnd ?: return null
    val gap = nextStart - maxOf(previousEnd, captureReady)
    if (preserveTiming) return gap.takeIf { it > 0 }?.coerceAtMost(3_600_000L)
    if (gap < 150L) return null
    return (((gap + 25L) / 50L) * 50L).coerceAtMost(3_600_000L)
}
