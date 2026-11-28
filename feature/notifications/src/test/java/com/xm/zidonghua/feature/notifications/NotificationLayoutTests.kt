package com.xm.zidonghua.feature.notifications

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.base.notifications.NotificationIds
import com.xm.zidonghua.feature.notifications.model.ServiceNotificationState
import com.xm.zidonghua.feature.notifications.ui.ServiceNotificationBuilder
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = Application::class, qualifiers = "zh-rCN")
class NotificationLayoutTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val components = mockk<AppComponentsProvider>(relaxed = true) {
        every { scenarioActivityComponentName } returns ComponentName(context.packageName, "ScenarioActivity")
    }
    private val state = ServiceNotificationState("Test scenario", false, true)

    @Test fun `notification always uses the system template with a working scene entry`() {
        val notification = ServiceNotificationBuilder(context, "test", state, components).build()
        assertNull(notification.contentView)
        assertNull(notification.bigContentView)
        assertNull(notification.headsUpContentView)
        assertEquals("场景：Test scenario", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        notification.contentIntent.send()
        assertEquals(components.scenarioActivityComponentName,
            shadowOf(context as Application).nextStartedActivity.component)
    }

    @Test fun `classic controls retain state-dependent labels and their original actions`() {
        val builder = ServiceNotificationBuilder(context, "test", state, components)
        for (running in listOf(false, true)) for (visible in listOf(false, true)) {
            builder.updateState(context, state.copy(isScenarioRunning = running, isMenuVisible = visible))
            val actions = builder.build().actions
            assertEquals(listOf(if (running) "停止" else "开始", if (visible) "隐藏菜单" else "显示菜单", "结束"),
                actions.map { it.title.toString() })
            assertEquals(listOf(if (running) "PAUSE" else "PLAY", if (visible) "HIDE" else "SHOW", "STOP")
                .map { "com.xm.zidonghua.$it" },
                actions.map { shadowOf(it.actionIntent).savedIntent.action })
        }
    }

    @Test fun `system buttons dispatch private controls and live updates retain the classic layout`() = runTest {
        val listener = mockk<ServiceNotificationListener>(relaxed = true)
        val manager=context.getSystemService(NotificationManager::class.java)
        val controller = ServiceNotificationController(context, components, listener, StandardTestDispatcher(testScheduler),
            { manager.notify(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID,it) },
            { manager.cancel(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID) }, {true})
        val initial = controller.createNotification(context, "Test scenario", false, true)
        try {
            initial.actions.forEach { it.actionIntent.send() }
            shadowOf(Looper.getMainLooper()).idle()
            verify(exactly = 1) { listener.onPlay() }
            verify(exactly = 1) { listener.onHide() }
            verify(exactly = 1) { listener.onStop() }

            controller.updateNotification(context, true, false)
            runCurrent()
            val updated = shadowOf(context.getSystemService(NotificationManager::class.java))
                .getNotification(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID)
            assertNotNull(updated)
            assertNull(updated.bigContentView)
            assertEquals(listOf("停止", "显示菜单", "结束"), updated.actions.map { it.title.toString() })
            updated.actions.take(2).forEach { it.actionIntent.send() }
            shadowOf(Looper.getMainLooper()).idle()
            verify(exactly = 1) { listener.onPause() }
            verify(exactly = 1) { listener.onShow() }
        } finally { controller.release();runCurrent() }
    }
}
