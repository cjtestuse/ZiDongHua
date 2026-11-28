package com.xm.zidonghua.core.common.actions.notification

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.notifications.NotificationIds
import com.xm.zidonghua.core.common.actions.model.ActionNotificationGroup
import com.xm.zidonghua.core.common.actions.model.ActionNotificationRequest
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 33], application = Application::class)
class ActionNotificationContentTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val posted = mutableListOf<Posted>()
    private val scheduler = mockk<NotificationScheduler> {
        every { schedule(any(), any(), any()) } answers {
            posted += Posted(firstArg(), secondArg(), thirdArg())
        }
    }
    private val executor = NotificationRequestExecutor(context, NotificationIds(), scheduler)
    private val request = ActionNotificationRequest(
        actionId = 10, eventId = 20, title = "通知", message = "wqwqwqwq",
        groupName = "新规则", importance = NotificationManager.IMPORTANCE_HIGH,
    )

    @Before fun allowNotifications() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        executor.init(context)
    }

    @Test fun `configured text is visible in both the action and collapsed group preview`() {
        executor.postNotification(request)
        val (id, notification, group) = posted.single()
        assertEquals(request.title, notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertBody(request.message, notification)
        val summary = group.summaryBuilder.build()
        assertEquals(request.groupName, summary.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertBody(request.message, summary)
        assertEquals(notification.group, summary.group)
        assertTrue(summary.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertNotEquals(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID, id)
        assertNotEquals(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID, group.summaryId)
    }

    @Test fun `long multiline text is retained for expanding either notification`() {
        val message = "第一行\n" + "这是一条较长的通知正文。".repeat(40) + "\n最后一行"
        executor.postNotification(request.copy(message = message))
        val entry = posted.single()
        assertBody(message, entry.notification)
        assertBody(message, entry.group.summaryBuilder.build())
    }

    @Test fun `updating one action refreshes the group preview without reusing old text`() {
        executor.postNotification(request)
        executor.postNotification(request.copy(message = "更新后的正文"))
        assertEquals(posted[0].id, posted[1].id)
        assertEquals(posted[0].group.summaryId, posted[1].group.summaryId)
        assertEquals(posted[0].group.groupName, posted[1].group.groupName)
        assertBody("更新后的正文", posted[1].group.summaryBuilder.build())
    }

    @Test fun `rules with identical display names have independent notification groups`() {
        executor.postNotification(request)
        executor.postNotification(request.copy(actionId = 11, eventId = 21, message = "另一条规则"))
        assertNotEquals(posted[0].notification.group, posted[1].notification.group)
        assertNotEquals(posted[0].group.summaryId, posted[1].group.summaryId)
        assertBody(request.message, posted[0].group.summaryBuilder.build())
        assertBody("另一条规则", posted[1].group.summaryBuilder.build())
    }

    @Test fun `unsupported importance cannot schedule an invalid notification`() {
        executor.postNotification(request.copy(importance = NotificationManager.IMPORTANCE_NONE))
        assertTrue(posted.isEmpty())
    }

    private fun assertBody(message: String, notification: Notification) {
        assertEquals(message, notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(message, notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
    }

    private data class Posted(val id: Int, val notification: Notification, val group: ActionNotificationGroup)
}
