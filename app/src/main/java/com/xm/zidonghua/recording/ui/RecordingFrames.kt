package com.xm.zidonghua.recording.ui

import android.view.Choreographer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Let updated input windows reach the system before injecting, without a fixed 120 ms delay. */
internal suspend fun awaitRecorderInputFrames() = suspendCancellableCoroutine<Unit> { continuation ->
    val choreographer = Choreographer.getInstance()
    var remaining = 2
    val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!continuation.isActive) return
            if (--remaining == 0) continuation.resume(Unit)
            else choreographer.postFrameCallback(this)
        }
    }
    continuation.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
    choreographer.postFrameCallback(callback)
}
