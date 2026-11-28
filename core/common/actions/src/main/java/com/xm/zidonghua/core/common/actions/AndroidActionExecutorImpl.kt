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
package com.xm.zidonghua.core.common.actions

import com.xm.zidonghua.core.base.diagnostics.*

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.util.Log

import com.xm.zidonghua.core.common.actions.gesture.GestureExecutor
import com.xm.zidonghua.core.common.actions.model.ActionNotificationRequest
import com.xm.zidonghua.core.common.actions.notification.NotificationRequestExecutor
import com.xm.zidonghua.core.common.actions.text.TextExecutor

import kotlinx.coroutines.delay
import java.io.PrintWriter
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext


@Singleton
internal class AndroidActionExecutorImpl @Inject constructor(
    private val gestureExecutor: GestureExecutor,
    private val notificationRequestExecutor: NotificationRequestExecutor,
    private val textExecutor: TextExecutor,
    @param:ApplicationContext private val applicationContext: Context,
    @param:com.xm.zidonghua.core.base.di.Dispatcher(com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.Default)
    private val computationDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
) : AndroidActionExecutor {
    private val activityLaunchDiagnostics = ActivityLaunchDiagnostics(applicationContext) { accessibilityService }

    /** Keep the service in a week reference to avoid potential leak. */
    @Volatile private var accessibilityServiceRef: WeakReference<AccessibilityService>? = null
    private val accessibilityService: AccessibilityService?
        get() {
            val ref = accessibilityServiceRef ?: let {
                Log.w(TAG, "Can't get accessibility service, init has not been called")
                return null
            }
            return ref.get() ?: let {
                Log.w(TAG, "Can't get accessibility service, it has been destroyed")
                null
            }
        }

    override fun init(service: AccessibilityService) {
        accessibilityServiceRef = WeakReference(service)
        notificationRequestExecutor.init(service)
    }

    override fun resetState() {
        activityLaunchDiagnostics.reset()
        gestureExecutor.clear()
        notificationRequestExecutor.clear()
    }

    override fun clear() {
        resetState()
        touchInjector = null
        accessibilityServiceRef = null
    }

    override suspend fun dispatchGesture(gestureDescription: GestureDescription) {
        val service = accessibilityService ?: run {
            DiagnosticLog.begin(DiagnosticOperation.GESTURE).finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SERVICE_UNAVAILABLE); return
        }
        if (!gestureExecutor.dispatchGesture(service, gestureDescription)) {
            Log.w(TAG, "System did not execute the gesture properly, delaying processing to avoid spamming slow system")
            delay(500)
        }
    }

    override suspend fun dispatchGestureWithResult(gestureDescription: GestureDescription): Boolean {
        val service = accessibilityService ?: run {
            DiagnosticLog.begin(DiagnosticOperation.GESTURE).finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SERVICE_UNAVAILABLE); return false
        }
        return gestureExecutor.dispatchGesture(service, gestureDescription)
    }

    @Volatile private var touchInjector: com.xm.zidonghua.core.common.actions.gesture.TouchGestureInjector? = null
    override fun setTouchGestureInjector(injector: com.xm.zidonghua.core.common.actions.gesture.TouchGestureInjector?) { touchInjector = injector }
    override suspend fun beginTouchPlaybackSession() { touchInjector?.beginSession() }
    override suspend fun endTouchPlaybackSession() { touchInjector?.endSession() }
    override fun canBatchTouchActions(): Boolean = touchInjector?.isAvailable() == true
    override suspend fun dispatchTouchGesture(gesture: com.xm.zidonghua.core.base.gesture.TouchGesture): Boolean =
        kotlinx.coroutines.withContext(computationDispatcher) {
            DiagnosticLog.trace(DiagnosticOperation.TOUCH_REPLAY,
                mapOf(DiagnosticMetric.COUNT to gesture.strokes.size.toLong())) { diagnostic ->
                if (!gesture.isValid()) {
                    diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
                    return@trace false
                }
                val injector = touchInjector
                val adb = injector?.isAvailable() == true
                DiagnosticLog.record(DiagnosticEvent.OPERATION_PHASE, DiagnosticLog.context.metrics() + mapOf(
                    DiagnosticMetric.OPERATION to DiagnosticOperation.TOUCH_REPLAY.code,
                    DiagnosticMetric.MODE to if (adb) 1L else 0L))
                val completed = if (adb) requireNotNull(injector).replay(gesture)
                    else com.xm.zidonghua.core.common.actions.gesture.replayTouchGesture(gesture, ::dispatchGestureWithResult)
                if (!completed) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SYSTEM_REJECTED)
                completed
            }
        }

    override fun performGlobalActionWithResult(globalAction: Int): Boolean = reportActionResult(DiagnosticOperation.SYSTEM_ACTION, globalAction.toLong()) {
        accessibilityService?.performGlobalAction(globalAction) == true
    }

    override suspend fun awaitSystemNavigation() = DiagnosticLog.trace(DiagnosticOperation.NAVIGATION_WAIT) { diagnostic ->
        diagnostic.phase(DiagnosticPhase.WAITING_FOR_CALLBACK)
        // Window queries can make synchronous Binder calls. Keep polling off the menu's
        // Looper, including the first query while its window is being resized.
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            SystemNavigationWaiter(android.os.SystemClock::uptimeMillis, ::navigationWindows).await()
        }
        when (result) {
            NavigationWaitResult.STABLE -> Unit
            NavigationWaitResult.UNAVAILABLE -> diagnostic.finish(DiagnosticOutcome.UNMET, DiagnosticReason.UNSUPPORTED)
            NavigationWaitResult.TIMEOUT -> throw NavigationTransitionException()
        }
    }

    @Suppress("DEPRECATION")
    private fun navigationWindows(): List<NavigationWindow>? = try {
        accessibilityService?.windows?.let { windows ->
            try {
                windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION ||
                    it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM }
                    .map { window ->
                        val bounds = android.graphics.Rect(); window.getBoundsInScreen(bounds)
                        NavigationWindow(window.id, window.isActive, window.isFocused,
                            bounds.left, bounds.top, bounds.right, bounds.bottom)
                    }.sortedBy { it.id }
            } finally { windows.forEach { it.recycle() } }
        }
    } catch (_: Exception) { null }

    override fun writeTextOnFocusedItemWithResult(text: String, validate: Boolean): Boolean = reportActionResult(DiagnosticOperation.TEXT_INPUT) {
        accessibilityService?.let { textExecutor.writeText(it, text, validate) } == true
    }

    override fun startActivityWithResult(intent: Intent): Boolean =
        activityLaunchDiagnostics.start(intent, ActivityLaunchRequest()).accepted

    override suspend fun startActivityWithDiagnostics(intent: Intent, request: ActivityLaunchRequest): ActivityLaunchResult =
        activityLaunchDiagnostics.startPrepared(intent, request)

    override fun getActivityLaunchResult(trace: Long): ActivityLaunchResult? = activityLaunchDiagnostics.result(trace)
    override suspend fun awaitActivityLaunchResult(trace: Long): ActivityLaunchResult? = activityLaunchDiagnostics.awaitResult(trace)

    override fun sendBroadcastWithResult(intent: Intent): Boolean = reportActionResult(DiagnosticOperation.BROADCAST) {
        val service = accessibilityService ?: return@reportActionResult false
        service.sendBroadcast(intent)
        true
    }

    private fun reportActionResult(operation: DiagnosticOperation, kind: Long = -1, action: () -> Boolean): Boolean =
        DiagnosticLog.traceSync(operation, mapOf(DiagnosticMetric.KIND to kind)) { diagnostic ->
            try {
                val connected = accessibilityService != null
                action().also { accepted ->
                    if (!accepted) {
                        diagnostic.finish(DiagnosticOutcome.REJECTED, if (connected) DiagnosticReason.SYSTEM_REJECTED else DiagnosticReason.SERVICE_UNAVAILABLE)
                        DiagnosticLog.record(DiagnosticEvent.ACTION_FAILED, DiagnosticLog.context.metrics())
                    } else diagnostic.finish(if (operation == DiagnosticOperation.BROADCAST) DiagnosticOutcome.DISPATCHED else DiagnosticOutcome.COMPLETED)
                }
            } catch (failure: Exception) {
                diagnostic.finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, failure)
                reportFailure(failure); false
            }
        }

    private fun reportFailure(failure: Exception) {
        DiagnosticLog.record(DiagnosticEvent.ACTION_FAILED, failure = failure)
        Log.w(TAG, "Android rejected an action: ${failure.javaClass.simpleName}")
    }

    override fun performGlobalAction(globalAction: Int) { performGlobalActionWithResult(globalAction) }

    override fun writeTextOnFocusedItem(text: String, validate: Boolean) {
        val service = accessibilityService ?: run {
            DiagnosticLog.begin(DiagnosticOperation.TEXT_INPUT).finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SERVICE_UNAVAILABLE); return
        }
        textExecutor.writeText(service, text, validate)
    }

    override fun startActivity(intent: Intent) {
        startActivityWithResult(intent)
    }

    override fun sendBroadcast(intent: Intent) { sendBroadcastWithResult(intent) }

    override fun postNotification(notificationRequest: ActionNotificationRequest) {
        accessibilityService ?: return // No need for service here, but init state is bound to it
        notificationRequestExecutor.postNotification(notificationRequest)
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        gestureExecutor.dump(writer, prefix)
    }
}

private const val TAG = "ServiceActionExecutor"

private class NavigationTransitionException : IllegalStateException("系统导航后窗口持续切换，后续动作已停止，请重试"), DiagnosticFailure {
    override val diagnosticReason = DiagnosticReason.NAVIGATION_NOT_SETTLED
    override val diagnosticCode = 0L
}
