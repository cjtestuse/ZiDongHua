/*
 * Copyright (C) 2025 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.core.common.actions.gesture

import com.xm.zidonghua.core.base.diagnostics.*
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.GestureResultCallback
import android.accessibilityservice.GestureDescription
import android.util.Log

import com.xm.zidonghua.core.base.Dumpable
import com.xm.zidonghua.core.base.addDumpTabulationLvl

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.Default
import java.io.PrintWriter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds


@Singleton
internal class GestureExecutor @Inject constructor(
    @param:Dispatcher(Default) private val computationDispatcher: CoroutineDispatcher,
) : Dumpable {

    private val completedGestures = java.util.concurrent.atomic.AtomicLong()
    private val cancelledGestures = java.util.concurrent.atomic.AtomicLong()
    private val errorGestures = java.util.concurrent.atomic.AtomicLong()


    fun clear() {
        completedGestures.set(0)
        cancelledGestures.set(0)
        errorGestures.set(0)
    }

    suspend fun dispatchGesture(service: AccessibilityService, gesture: GestureDescription): Boolean =
        withContext(computationDispatcher) {
            // Android samples the entire gesture in dispatchGesture before its Binder call.
            // This API synchronizes its own state; a null callback Handler still uses the service's main Looper.
            DiagnosticLog.trace(DiagnosticOperation.GESTURE, mapOf(DiagnosticMetric.COUNT to gesture.strokeCount.toLong())) { diagnostic ->
                val rejection = java.util.concurrent.atomic.AtomicReference(DiagnosticReason.SYSTEM_REJECTED)
                diagnostic.phase(DiagnosticPhase.WAITING_FOR_CALLBACK)
                val result = withTimeoutOrNull(gesture.timeoutDurationMs().milliseconds) {
                    suspendCancellableCoroutine { continuation ->
                        try {
                            val accepted = service.dispatchGesture(
                                /* gesture = */ gesture,
                                /* callback = */ object : GestureResultCallback() {
                                    override fun onCompleted(g: GestureDescription?) = continuation.safeResume(true)
                                    override fun onCancelled(g: GestureDescription?) { rejection.set(DiagnosticReason.CALLBACK_CANCELLED); continuation.safeResume(false) }
                                },
                                /* handler = */ null,
                            )
                            if (!accepted) continuation.safeResume(false)
                        } catch (rEx: RuntimeException) {
                            diagnostic.finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, rEx)
                            Log.w(TAG, "Gesture dispatch failed: ${rEx.javaClass.simpleName}")
                            continuation.safeResume(false)
                        }
                    }
                }

                if (result == null) {
                    Log.w(TAG, "Gesture error, timeout or system error occurred.")
                    errorGestures.incrementAndGet()
                    diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.TIMEOUT)
                    return@trace false
                }

                if (!result) {
                    Log.w(TAG, "Gesture has been cancelled.")
                    cancelledGestures.incrementAndGet()
                    diagnostic.finish(DiagnosticOutcome.REJECTED, rejection.get())
                    return@trace false
                }

                completedGestures.incrementAndGet()
                true
            }
        }


    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        val contentPrefix = "${prefix.addDumpTabulationLvl()}- "

        writer.apply {
            append(prefix).println("* GestureExecutor:")
            append(contentPrefix).append("Completed=$completedGestures").println()
            append(contentPrefix).append("Cancelled=$cancelledGestures").println()
            append(contentPrefix).append("Error=$errorGestures").println()
        }
    }
}

private fun <T> Continuation<T>.safeResume(value: T): Unit =
    try {
        resume(value)
    } catch (isEx: IllegalStateException) {
        Log.w(TAG, "Continuation have already been resumed. Did the same event got two results ?: ${isEx.javaClass.simpleName}")
        Unit
    }

private fun GestureDescription.durationMs(): Long {
    var maxEndTime = 0L
    for (i in 0 until strokeCount) {
        val stroke = getStroke(i)
        maxEndTime = maxOf(maxEndTime, stroke.startTime + stroke.duration)
    }

    return maxEndTime
}

private fun GestureDescription.timeoutDurationMs(): Long =
    (durationMs() * GESTURE_CALLBACK_TIMEOUT_DURATION_RATIO_MS + GESTURE_CALLBACK_SCHEDULING_MARGIN_MS)
        .coerceAtMost(GESTURE_CALLBACK_TIMEOUT_MAX_MS)

// Short recorded taps still need time for input dispatch and a main-thread callback.
// The callback resumes immediately; this only bounds a missing callback. Account
// for delayed input delivery separately from the gesture's recorded duration.
private const val GESTURE_CALLBACK_SCHEDULING_MARGIN_MS = 2_000L
private const val GESTURE_CALLBACK_TIMEOUT_MAX_MS = 65_000L
private const val GESTURE_CALLBACK_TIMEOUT_DURATION_RATIO_MS = 2

private const val TAG = "GestureExecutor"
