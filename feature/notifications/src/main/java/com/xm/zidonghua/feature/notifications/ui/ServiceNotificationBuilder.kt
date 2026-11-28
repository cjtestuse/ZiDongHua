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
package com.xm.zidonghua.feature.notifications.ui

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat

import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.feature.notifications.R
import com.xm.zidonghua.core.ui.utils.notificationIconResId
import com.xm.zidonghua.feature.notifications.model.ServiceNotificationAction
import com.xm.zidonghua.feature.notifications.model.ServiceNotificationState
import com.xm.zidonghua.feature.notifications.model.getPendingIntent

internal class ServiceNotificationBuilder(
    context: Context,
    channelId: String,
    initialState: ServiceNotificationState,
    private val appComponentsProvider: AppComponentsProvider,
) : NotificationCompat.Builder(context, channelId) {

    // PendingIntent creation is synchronous system IPC. Resolve every control once
    // when the menu is opened, rather than rebuilding them on a play/pause click.
    private val controls = listOf(ServiceNotificationAction.Play, ServiceNotificationAction.Pause,
        ServiceNotificationAction.Hide, ServiceNotificationAction.Show, ServiceNotificationAction.Stop)
        .associateWith { action -> NotificationCompat.Action(action.iconRes,
            context.getString(action.textRes), action.getPendingIntent(context, appComponentsProvider)) }

    init {
        setContentTitle(context.getString(R.string.notification_title, initialState.scenarioName))
        setContentText(context.getString(R.string.notification_message))
        setContentIntent(ServiceNotificationAction.Config.getPendingIntent(context, appComponentsProvider))
        setSmallIcon(notificationIconResId())
        setCategory(Notification.CATEGORY_SERVICE)
        setOngoing(true)
        setLocalOnly(true)
        setOnlyAlertOnce(true)

        updateState(context, initialState)
    }

    fun updateState(context: Context, state: ServiceNotificationState) {
        clearActions()

        addServiceNotificationAction(
            context,
            if (state.isScenarioRunning) ServiceNotificationAction.Pause else ServiceNotificationAction.Play,
        )
        addServiceNotificationAction(
            context,
            if (state.isMenuVisible) ServiceNotificationAction.Hide else ServiceNotificationAction.Show,
        )
        addServiceNotificationAction(context, ServiceNotificationAction.Stop)
    }

    private fun ServiceNotificationBuilder.addServiceNotificationAction(
        context: Context,
        action: ServiceNotificationAction,
    ) =
        addAction(checkNotNull(controls[action]))
}
