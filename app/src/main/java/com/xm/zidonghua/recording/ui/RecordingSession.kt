package com.xm.zidonghua.recording.ui

/** User intent survives overlay navigation and orientation changes. Each resume begins a new segment. */
internal class RecordingSession {
    var isPaused = false
        private set
    private var previousGestureEnd: Long? = null
    private var captureReadyAt = 0L

    fun pause() {
        isPaused = true
        previousGestureEnd = null
    }

    fun resume() {
        isPaused = false
        previousGestureEnd = null
    }

    fun captureReady(timeMs: Long) { captureReadyAt = timeMs }

    fun gapBefore(timeMs: Long, preserveTiming: Boolean = false): Long? =
        if (isPaused) null else recordedGapDuration(previousGestureEnd, captureReadyAt, timeMs, preserveTiming)

    fun gestureFinished(timeMs: Long) {
        if (!isPaused) previousGestureEnd = timeMs
    }
}
