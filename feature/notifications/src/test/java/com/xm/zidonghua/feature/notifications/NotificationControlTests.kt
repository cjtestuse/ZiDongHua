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
package com.xm.zidonghua.feature.notifications

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.feature.notifications.model.ServiceNotificationAction
import com.xm.zidonghua.feature.notifications.model.getPendingIntent
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = Application::class)
class NotificationControlTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val components = mockk<AppComponentsProvider>(relaxed = true) {
        every { scenarioActivityComponentName } returns ComponentName(context.packageName, "ScenarioActivity")
    }

    @Test
    fun `all notification control intents are immutable and restricted to this package`() {
        listOf(ServiceNotificationAction.Play, ServiceNotificationAction.Pause,
            ServiceNotificationAction.Show, ServiceNotificationAction.Hide, ServiceNotificationAction.Stop
        ).forEach { action ->
            val pending = action.getPendingIntent(context, components)
            assertEquals(context.packageName, Shadows.shadowOf(pending).savedIntent.`package`)
            assertTrue(pending.isImmutable)
        }
        val activity = ServiceNotificationAction.Config.getPendingIntent(context, components)
        assertEquals(components.scenarioActivityComponentName, Shadows.shadowOf(activity).savedIntent.component)
    }

    @Test
    fun `control receiver is not exported and own notification actions still work`() {
        var controlFlags: Int? = null
        val recordingContext = object : ContextWrapper(context) {
            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter,
                broadcastPermission: String?, scheduler: Handler?, flags: Int): Intent? {
                if (filter.hasAction("com.xm.zidonghua.PLAY")) controlFlags = flags
                return super.registerReceiver(receiver, filter, broadcastPermission, scheduler, flags)
            }
        }
        val listener = mockk<ServiceNotificationListener>(relaxed = true)
        val controller = ServiceNotificationController(recordingContext, components, listener)
        controller.createNotification(recordingContext, "Notification test", false, true)
        try {
            assertEquals(ContextCompat.RECEIVER_NOT_EXPORTED, controlFlags)
            ServiceNotificationAction.Play.getPendingIntent(recordingContext, components).send()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            verify(exactly = 1) { listener.onPlay() }
        } finally {
            controller.destroyNotification()
        }
        ServiceNotificationAction.Play.getPendingIntent(recordingContext, components).send()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        verify(exactly = 1) { listener.onPlay() }
    }
}
