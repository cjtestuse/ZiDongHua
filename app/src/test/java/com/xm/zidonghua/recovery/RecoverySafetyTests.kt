package com.xm.zidonghua.recovery

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Looper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RecoverySafetyTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    @Before fun setup() {
        File(app.noBackupFilesDir, "startup-recovery").deleteRecursively()
        app.setTheme(R.style.AppTheme)
    }
    @After fun cleanup() { unmockkAll(); app.deleteDatabase("unified_automation") }

    private fun await(check: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!check() && System.nanoTime() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertTrue("Recovery operation did not complete", check())
    }

    @Test fun `recovery stays isolated without adding another recent app and the main app stays in recents`() {
        val recovery = app.packageManager.getActivityInfo(ComponentName(app, StartupRecoveryActivity::class.java), 0)
        val main = app.packageManager.getActivityInfo(ComponentName(app, com.xm.zidonghua.scenarios.ScenarioActivity::class.java), 0)
        assertTrue(recovery.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertEquals(0, main.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS)
        assertNotEquals(main.processName, recovery.processName)
        assertNotEquals(main.taskAffinity, recovery.taskAffinity)
    }

    @Test fun `healthy recovery launcher finishes after handing off to the main task`() {
        val host = Robolectric.buildActivity(StartupRecoveryActivity::class.java).setup()
        try {
            val activity = host.get()
            await { activity.isFinishing }
            val next = shadowOf(activity).nextStartedActivity
            assertEquals(StartupGateActivity::class.java.name, next.component?.className)
            assertTrue(next.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally { host.pause().stop().destroy() }
    }

    @Test fun `recovery opens with unreadable app data and cancelling reset preserves it`() {
        val database = app.getDatabasePath("unified_automation")
        database.parentFile!!.mkdirs(); database.writeText("synthetic preserved database")
        app.getSharedPreferences("interface_display", 0).edit().putInt("portrait_text_size", 3).commit()
        StartupFailureStore(app).record(StartupFailure.capture(IllegalStateException("Room cannot verify the data integrity")))
        val activity = Robolectric.buildActivity(StartupRecoveryActivity::class.java,
            Intent(app, StartupRecoveryActivity::class.java).putExtra("recovery.manual", true)).setup()
        try {
            val view = activity.get()
            await { view.findViewById<TextView>(R.id.recovery_detail).text.contains("DATA_FORMAT") }
            assertTrue(view.findViewById<android.view.View>(R.id.recovery_export).isEnabled)
            assertNull(shadowOf(view).nextStartedActivity)
            view.findViewById<android.view.View>(R.id.recovery_reset).performClick()
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            assertTrue(dialog.isShowing)
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            assertEquals("synthetic preserved database", database.readText())
            assertNotNull(StartupFailureStore(app).pending())
            view.findViewById<android.view.View>(R.id.recovery_retry).performClick()
            await { shadowOf(view).peekNextStartedActivity() != null }
            assertEquals(StartupGateActivity::class.java.name, shadowOf(view).nextStartedActivity.component?.className)
            assertTrue(view.isFinishing)
            assertNull(StartupFailureStore(app).pending())
            assertNotNull(StartupFailureStore(app).lastFailure())
            assertEquals("synthetic preserved database", database.readText())
        } finally { activity.pause().stop().destroy() }
    }

    @Test fun `fatal handler persists safe evidence and always delegates to Android handler`() {
        val previous = mockk<Thread.UncaughtExceptionHandler>(relaxed = true)
        val failure = IllegalArgumentException("SYNTHETIC_PRIVATE_TEXT")
        StartupCrashHandler(app, previous).uncaughtException(Thread.currentThread(), failure)
        verify(exactly = 1) { previous.uncaughtException(Thread.currentThread(), failure) }
        assertFalse(checkNotNull(StartupFailureStore(app).pending()).toJson().toString().contains("SYNTHETIC_PRIVATE_TEXT"))
        // Even storage/context failure must not swallow the fatal exception or block Android's handler.
        val broken = mockk<Context>()
        every { broken.noBackupFilesDir } throws IllegalStateException("unavailable")
        every { broken.applicationInfo } throws IllegalStateException("unavailable")
        StartupCrashHandler(broken, previous).uncaughtException(Thread.currentThread(), failure)
        verify(exactly = 2) { previous.uncaughtException(Thread.currentThread(), failure) }
    }

    @Test fun `system fallback accepts main process native crash but ignores stop and recovery process exits`() {
        val context = spyk<Context>(app)
        val manager = mockk<ActivityManager>()
        every { context.getSystemService(ActivityManager::class.java) } returns manager
        val now = System.currentTimeMillis()
        fun exit(process: String, reason: Int, time: Long) = mockk<ApplicationExitInfo> {
            every { processName } returns process
            every { this@mockk.reason } returns reason
            every { timestamp } returns time
        }
        val native = exit(app.packageName, ApplicationExitInfo.REASON_CRASH_NATIVE, now - 1000)
        every { manager.getHistoricalProcessExitReasons(app.packageName, 0, 12) } returns listOf(
            exit(app.packageName + ":recovery", ApplicationExitInfo.REASON_CRASH, now),
            exit(app.packageName, ApplicationExitInfo.REASON_USER_REQUESTED, now), native)
        val store = StartupFailureStore(context)
        val failure = checkNotNull(store.recoverSystemExit(context))
        assertEquals(StartupFailureReason.NATIVE_CRASH, failure.reason)
        assertEquals(ApplicationExitInfo.REASON_CRASH_NATIVE, failure.exitReason)
        assertTrue(store.acknowledge(failure))
        assertNull(store.recoverSystemExit(context))
        assertTrue(store.clear())
        assertNull(store.lastFailure())
        assertNull(store.recoverSystemExit(context))
    }

    @Test fun `restored file picker result waits for initialization before exporting`() {
        val application = spyk(app)
        val manager = mockk<ActivityManager>()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { application.getSystemService(ActivityManager::class.java) } returns manager
        every { manager.getHistoricalProcessExitReasons(app.packageName, 0, 12) } answers {
            started.countDown(); check(release.await(5, TimeUnit.SECONDS)); emptyList()
        }
        val file = File(app.cacheDir, "restored-picker.zip").apply { delete() }
        val model = RecoveryViewModel(application)
        val models = androidx.lifecycle.ViewModelStore().apply { put("recovery", model) }
        try {
            model.initialize(true, null)
            assertTrue(started.await(2, TimeUnit.SECONDS))
            model.fileSelected(Uri.fromFile(file))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(RecoveryOperation.IDLE, model.state.value.operation)
            assertFalse(file.exists())
            release.countDown()
            await { model.state.value.message == R.string.diagnostics_exported }
            assertFalse(model.state.value.loading)
            java.util.zip.ZipFile(file).use { assertNotNull(it.getEntry("failure.json")) }
        } finally { release.countDown(); models.clear(); file.delete() }
    }
}
