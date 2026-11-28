package com.xm.zidonghua.core.common.overlays.menu

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.SurfaceControl
import android.view.View
import android.view.ViewTreeObserver
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Await the actual window update once per menu transition, without polling or an extra idle frame. */
internal suspend fun View.awaitMenuFrameCommit(): Boolean = withTimeoutOrNull(2_000) {
    if (!isAttachedToWindow) awaitMenuAttachment()
    suspendCancellableCoroutine { continuation ->
        val handler = Handler(Looper.getMainLooper())
        val observer = viewTreeObserver
        var preDraw: ViewTreeObserver.OnPreDrawListener? = null
        var commit: Runnable? = null
        val ready = Runnable { if (continuation.isActive) continuation.resume(true) }
        val submitted = Runnable { if (continuation.isActive) postOnAnimation(ready) }
        continuation.invokeOnCancellation {
            handler.post {
                removeCallbacks(ready); handler.removeCallbacks(submitted)
                if (observer.isAlive) {
                    preDraw?.let(observer::removeOnPreDrawListener)
                    if (Build.VERSION.SDK_INT >= 29) commit?.let(observer::unregisterFrameCommitCallback)
                }
            }
        }
        try {
            if (!isAttachedToWindow) {
                continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            val surface = if (Build.VERSION.SDK_INT >= 33 && isHardwareAccelerated) rootSurfaceControl else null
            val committed = if (surface != null && Build.VERSION.SDK_INT >= 33) {
                SurfaceControl.Transaction().use { transaction ->
                    transaction.addTransactionCommittedListener({ handler.post(it) }, { ready.run() })
                    surface.applyTransactionOnDraw(transaction)
                }
            } else false
            if (!committed) {
                if (Build.VERSION.SDK_INT >= 29 && isHardwareAccelerated) {
                    commit = submitted
                    observer.registerFrameCommitCallback(submitted)
                } else {
                    preDraw = object : ViewTreeObserver.OnPreDrawListener {
                        override fun onPreDraw(): Boolean {
                            if (observer.isAlive) observer.removeOnPreDrawListener(this)
                            handler.post(submitted)
                            return true
                        }
                    }
                    observer.addOnPreDrawListener(preDraw)
                }
            }
            invalidate()
        } catch (_: RuntimeException) {
            if (continuation.isActive) continuation.resume(false)
        }
    }
} ?: false

/** A newly added WindowManager root can attach after addView returns. */
private suspend fun View.awaitMenuAttachment() = suspendCancellableCoroutine<Unit> { continuation ->
    val handler = Handler(Looper.getMainLooper())
    val listener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            removeOnAttachStateChangeListener(this)
            if (continuation.isActive) continuation.resume(Unit)
        }
        override fun onViewDetachedFromWindow(view: View) = Unit
    }
    addOnAttachStateChangeListener(listener)
    continuation.invokeOnCancellation { handler.post { removeOnAttachStateChangeListener(listener) } }
    if (isAttachedToWindow) listener.onViewAttachedToWindow(this)
}
