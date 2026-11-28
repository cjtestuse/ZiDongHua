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
package com.xm.zidonghua.core.common.actions.notification

import com.xm.zidonghua.core.base.diagnostics.*
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.os.Build
import android.util.Log

import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

import com.xm.zidonghua.core.common.permissions.model.PermissionPostNotification
import com.xm.zidonghua.core.base.notifications.NotificationIds
import com.xm.zidonghua.core.common.actions.model.ActionNotificationRequest
import com.xm.zidonghua.core.ui.utils.notificationIconResId

import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class NotificationRequestExecutor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val notificationIds: NotificationIds,
    private val scheduler: NotificationScheduler,
) {

    private val notificationManager: NotificationManagerCompat =
        NotificationManagerCompat.from(context)

    private val notificationGroups: ActionNotificationGroups =
        ActionNotificationGroups(notificationIds)

    fun init(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.apply {
                createActionNotificationChannelGroup(context)
                createActionNotificationChannelLow(context)
                createActionNotificationChannelDefault(context)
                createActionNotificationChannelHigh(context)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun postNotification(notificationRequest: ActionNotificationRequest) = DiagnosticLog.traceSync(DiagnosticOperation.NOTIFICATION, mapOf(DiagnosticMetric.KIND to notificationRequest.importance.toLong()), sampled = true) { diagnostic ->
        if (!PermissionPostNotification().checkIfGranted(context)) {
            diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.PERMISSION_DENIED); return@traceSync
        }

        val channelId = getActionNotificationChannelId(notificationRequest.importance) ?: let {
            diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
            Log.w(LOG_TAG, "Invalid notification importance")
            return@traceSync
        }
        val notificationGroup = notificationGroups.getGroup(context, notificationRequest) ?: let {
            diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.NOT_FOUND)
            Log.w(LOG_TAG, "Cannot find notification group for action")
            return@traceSync
        }

        val blocked = !notificationManager.areNotificationsEnabled() ||
            (Build.VERSION.SDK_INT >= 26 && notificationManager.getNotificationChannel(channelId)?.importance == android.app.NotificationManager.IMPORTANCE_NONE)
        if (blocked) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.CHANNEL_BLOCKED)
        val builder = NotificationCompat.Builder(context, channelId)
            .setContentTitle(notificationRequest.title)
            .setContentText(notificationRequest.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notificationRequest.message))
            .setSmallIcon(notificationIconResId())
            .setCategory(Notification.CATEGORY_REMINDER)
            .setGroup(notificationGroup.groupName)

        scheduler.schedule(
            id = notificationIds.getUserNotificationId(notificationRequest.actionId),
            notification = builder.build(),
            group = notificationGroup,
        )

        diagnostic.finish(DiagnosticOutcome.DISPATCHED)
        Unit
}

    fun clear() {
        // We don't want to remove another notification like the foreground service one
        notificationIds.resetDynamicIdsCache().forEach { notificationId ->
            notificationManager.cancel(notificationId)
        }
    }
}

private const val LOG_TAG = "NotificationRequestExecutor"
