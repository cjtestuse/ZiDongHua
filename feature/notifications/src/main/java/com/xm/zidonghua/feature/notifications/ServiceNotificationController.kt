/*
 * Copyright (C) 2024 Kevin Buzeau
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
package com.xm.zidonghua.feature.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.os.Build
import android.util.Log
import com.xm.zidonghua.core.base.diagnostics.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel

import androidx.core.app.NotificationManagerCompat
import com.xm.zidonghua.core.base.data.AppComponentsProvider

import com.xm.zidonghua.core.common.permissions.model.PermissionPostNotification
import com.xm.zidonghua.core.base.notifications.NotificationIds
import com.xm.zidonghua.feature.notifications.model.SERVICE_CHANNEL_ID
import com.xm.zidonghua.feature.notifications.model.ServiceNotificationState
import com.xm.zidonghua.feature.notifications.model.createZiDongHuaServiceNotificationChannel
import com.xm.zidonghua.feature.notifications.receivers.NotificationActionsReceiver
import com.xm.zidonghua.feature.notifications.ui.ServiceNotificationBuilder


/** System notification IPC must never share the floating menu's Looper. */
class ServiceNotificationController internal constructor(
    private val context: Context,
    private val appComponentsProvider: AppComponentsProvider,
    listener: ServiceNotificationListener,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
    private val publish: (Notification) -> Unit,
    private val remove: () -> Unit,
    private val canPost: () -> Boolean,
) {
    @SuppressLint("MissingPermission")
    constructor(context: Context, appComponentsProvider: AppComponentsProvider, listener: ServiceNotificationListener) : this(
        context, appComponentsProvider, listener, kotlinx.coroutines.Dispatchers.IO,
        { NotificationManagerCompat.from(context).notify(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID, it) },
        { NotificationManagerCompat.from(context).cancel(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID) },
        { PermissionPostNotification().checkIfGranted(context) },
    )

    private class Session(val builder: ServiceNotificationBuilder, initial: ServiceNotificationState) {
        @Volatile var desired = initial
        @Volatile var requested = false
    }
    @Volatile private var session: Session? = null
    private val receiver = NotificationActionsReceiver(listener::notifyAction)
    private val changes = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + dispatcher)
    // Only the worker reads/writes delivered or mutates an already published builder.
    private var delivered: Pair<Session, ServiceNotificationState>? = null
    private val worker = scope.launch {
        try {
            for (ignored in changes) try { deliverLatest() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: RuntimeException) { Log.w(TAG, "Service notification update failed: ${failure.javaClass.simpleName}") }
        } finally {
            // A completed Binder call can outlive cancellation; remove its result on release.
            if (session == null && delivered != null) runCatching { remove() }
        }
    }

    fun createNotification(context: Context, scenarioName: String?, isRunning: Boolean, isMenuVisible: Boolean): Notification {
        receiver.register(context, exported = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            NotificationManagerCompat.from(context).createNotificationChannel(createZiDongHuaServiceNotificationChannel(context))
        val state = ServiceNotificationState(scenarioName.orEmpty(), isRunning, isMenuVisible)
        // A fresh builder owns this session's title and cached immutable PendingIntents.
        val builder = ServiceNotificationBuilder(context, SERVICE_CHANNEL_ID, state, appComponentsProvider)
        val initial = builder.build()
        session = Session(builder, state)
        return initial
    }

    fun updateNotification(context: Context, isRunning: Boolean, isMenuVisible: Boolean) {
        val current = session ?: return
        val desired = current.desired.copy(isScenarioRunning = isRunning, isMenuVisible = isMenuVisible)
        if (desired == current.desired) return
        current.desired = desired
        current.requested = true
        changes.trySend(Unit)
    }

    private fun deliverLatest() {
        val current = session
        if (current == null) {
            if (delivered != null) DiagnosticLog.traceSync(DiagnosticOperation.SERVICE_NOTIFICATION,
                mapOf(DiagnosticMetric.MODE to 2L), sampled = false) { _ -> remove() }
            delivered = null
            // Reconcile a new session created while an old cancellation was in flight.
            session?.let { it.requested = true; changes.trySend(Unit) }
            return
        }
        if (!current.requested) return
        val desired = current.desired
        if (delivered?.first === current && delivered?.second == desired) return
        DiagnosticLog.traceSync(DiagnosticOperation.SERVICE_NOTIFICATION,
            mapOf(DiagnosticMetric.MODE to 1L, DiagnosticMetric.ACTIVE to if (desired.isScenarioRunning) 1L else 0L),
            sampled = false) { _ ->
            if (!canPost()) return@traceSync
            current.builder.updateState(context, desired)
            val notification = current.builder.build()
            if (session !== current || current.desired != desired) { changes.trySend(Unit); return@traceSync }
            publish(notification)
            delivered = current to desired
            if (session !== current) session?.let { it.requested = true }
            if (session !== current || current.desired != desired) changes.trySend(Unit)
        }
    }

    fun destroyNotification() {
        session = null
        receiver.unregister()
        changes.trySend(Unit)
    }

    /** Called only when the owning accessibility-service connection is released. */
    fun release() {
        destroyNotification()
        scope.cancel()
    }
}

private const val TAG = "ServiceNotificationManager"
