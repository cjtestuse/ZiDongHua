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

import android.content.Context
import androidx.core.app.NotificationCompat
import com.xm.zidonghua.core.base.notifications.NotificationIds
import com.xm.zidonghua.core.common.actions.model.ActionNotificationGroup
import com.xm.zidonghua.core.common.actions.model.ActionNotificationRequest
import com.xm.zidonghua.core.ui.utils.notificationIconResId


internal class ActionNotificationGroups(private val notificationIds: NotificationIds) {

    fun getGroup(context: Context, notificationRequest: ActionNotificationRequest): ActionNotificationGroup? {
        val groupKey = "zidonghua.rule.${notificationRequest.eventId}"
        val builder = notificationRequest.createSummaryNotificationBuilder(context, groupKey) ?: return null

        return ActionNotificationGroup(
            groupName = groupKey,
            summaryId = notificationIds.getSummaryNotificationId(notificationRequest.eventId),
            summaryBuilder = builder,
        )
    }
}

private fun ActionNotificationRequest.createSummaryNotificationBuilder(
    context: Context,
    groupKey: String,
): NotificationCompat.Builder? {
    val channelId = getActionNotificationChannelId(importance) ?: return null

    return NotificationCompat.Builder(context, channelId)
        .setContentTitle(groupName)
        .setContentText(message)
        .setStyle(NotificationCompat.BigTextStyle().bigText(message))
        .setSmallIcon(notificationIconResId())
        .setGroup(groupKey)
        .setGroupSummary(true)
}
