package com.xm.zidonghua.feature.notifications

import android.app.Application
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.data.AppComponentsProvider
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[33],application=Application::class,qualifiers="zh-rCN")
class NotificationDeliveryTests {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val components=mockk<AppComponentsProvider>(relaxed=true) {
        every { scenarioActivityComponentName } returns ComponentName(context.packageName,"ScenarioActivity")
    }
    private val listener=mockk<ServiceNotificationListener>(relaxed=true)

    @Test fun `slow notification IPC leaves the main looper available for menu drawing`() {
        val entered=CountDownLatch(1);val resume=CountDownLatch(1);val finished=CountDownLatch(1)
        val controller=ServiceNotificationController(context,components,listener,Dispatchers.IO,
            {
                assertNotSame(Looper.getMainLooper().thread,Thread.currentThread())
                entered.countDown()
                try { assertTrue(resume.await(5,TimeUnit.SECONDS)) } finally { finished.countDown() }
            },{}, { assertNotSame(Looper.getMainLooper().thread,Thread.currentThread());true })
        controller.createNotification(context,"Fixture",false,true)
        try {
            controller.updateNotification(context,true,true)
            assertTrue(entered.await(5,TimeUnit.SECONDS))
            var drawn=false
            Handler(Looper.getMainLooper()).post { drawn=true }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(drawn)
            assertEquals(1L,finished.count)
        } finally { resume.countDown();assertTrue(finished.await(5,TimeUnit.SECONDS));controller.release() }
    }

    @Test fun `queued states conflate and unchanged state does not call the system`()=runTest {
        val sent=mutableListOf<Notification>();var permissionChecks=0
        val controller=ServiceNotificationController(context,components,listener,StandardTestDispatcher(testScheduler),
            {sent+=it},{},{permissionChecks++;true})
        controller.createNotification(context,"Fixture",false,true)
        try {
            controller.updateNotification(context,true,true)
            controller.updateNotification(context,false,false)
            controller.updateNotification(context,true,false)
            assertTrue(sent.isEmpty());runCurrent()
            assertEquals(1,sent.size);assertEquals(1,permissionChecks)
            assertEquals(listOf("停止","显示菜单","结束"),sent.single().actions.map {it.title.toString()})
            repeat(10) {controller.updateNotification(context,true,false)}
            runCurrent();assertEquals(1,sent.size);assertEquals(1,permissionChecks)
        } finally {controller.release();runCurrent()}
    }

    @Test fun `closing before a queued update prevents stale notifications`()=runTest {
        val sent=mutableListOf<Notification>()
        val controller=ServiceNotificationController(context,components,listener,StandardTestDispatcher(testScheduler),{sent+=it},{},{true})
        controller.createNotification(context,"Old",false,true)
        controller.updateNotification(context,true,true)
        controller.destroyNotification()
        runCurrent();assertTrue(sent.isEmpty())
        controller.createNotification(context,"New",false,true)
        controller.updateNotification(context,true,false)
        runCurrent();assertEquals(1,sent.size)
        assertTrue(sent.single().extras.getString(Notification.EXTRA_TITLE)!!.contains("New"))
        controller.release();runCurrent()
    }

    @Test fun `an in flight notification is reconciled to the new session after stopping`() {
        val first=CountDownLatch(1);val resume=CountDownLatch(1);val latest=CountDownLatch(1)
        val sent=java.util.Collections.synchronizedList(mutableListOf<String>())
        val controller=ServiceNotificationController(context,components,listener,Dispatchers.IO,
            {
                val title=it.extras.getString(Notification.EXTRA_TITLE)!!
                if(title.contains("Old")) {first.countDown();assertTrue(resume.await(5,TimeUnit.SECONDS))}
                sent+=title
                if(title.contains("New"))latest.countDown()
            },{}, {true})
        controller.createNotification(context,"Old",false,true)
        try {
            controller.updateNotification(context,true,true)
            assertTrue(first.await(5,TimeUnit.SECONDS))
            controller.destroyNotification()
            controller.createNotification(context,"New",false,true)
            resume.countDown()
            assertTrue(latest.await(5,TimeUnit.SECONDS))
            assertTrue(sent.last().contains("New"))
        } finally {resume.countDown();controller.release()}
    }

    @Test fun `a system notification failure never stops automation or future updates`()=runTest {
        var attempted=0;val sent=mutableListOf<Notification>()
        val controller=ServiceNotificationController(context,components,listener,StandardTestDispatcher(testScheduler),
            {attempted++;if(attempted==1)throw SecurityException("Fixture");sent+=it},{},{true})
        controller.createNotification(context,"Fixture",false,true)
        try {
            controller.updateNotification(context,true,true);runCurrent();assertEquals(1,attempted)
            controller.updateNotification(context,false,false);runCurrent();assertEquals(2,attempted)
            assertEquals(1,sent.size)
        } finally {controller.release();runCurrent()}
    }
}
