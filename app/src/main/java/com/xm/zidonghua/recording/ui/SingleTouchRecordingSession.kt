package com.xm.zidonghua.recording.ui

import com.xm.zidonghua.core.base.gesture.TouchFrame
import com.xm.zidonghua.core.base.gesture.TouchGesture
import com.xm.zidonghua.core.base.gesture.TouchGestureCollector

/** Exactly one first-down/last-up gesture. Preparation time and later touches are excluded. */
internal class SingleTouchRecordingSession {
    enum class State { PREPARING, STARTING, RECORDING, FINISHING, CLOSED }
    var state = State.PREPARING
        private set
    private val collector = TouchGestureCollector()
    val rejected get() = collector.rejected

    fun start(): Boolean {
        if (state != State.PREPARING) return false
        collector.clear()
        state = State.STARTING
        return true
    }
    fun ready() { if (state == State.STARTING) state = State.RECORDING }
    fun accept(frame: TouchFrame): TouchGesture? {
        if (state != State.RECORDING) return null
        return collector.accept(frame)?.also { state = State.FINISHING }
    }
    fun reset() { if (state != State.CLOSED) { collector.clear(); state = State.PREPARING } }
    fun close() { collector.clear(); state = State.CLOSED }
}
