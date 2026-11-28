package com.xm.zidonghua.application

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.BuildConfig
import com.xm.zidonghua.ComponentConfig
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.data.getNotificationSettingsIntent
import com.xm.zidonghua.ui.MaterialUiTestApplication
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = MaterialUiTestApplication::class)
class ApplicationIdentityTests {
    @Test fun `new installation identity owns the existing activity and service classes`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("ZiDongHua", context.getString(R.string.app_name))
        assertEquals("com.xm.zidonghua", ComponentConfig.ORIGINAL_APP_ID)
        for (component in listOf(ComponentConfig.scenarioActivity, ComponentConfig.ziDongHuaService)) {
            assertEquals(ComponentConfig.ORIGINAL_APP_ID, component.packageName)
            assertNotNull(Class.forName(component.className))
        }
        assertTrue(BuildConfig.APPLICATION_ID == ComponentConfig.ORIGINAL_APP_ID ||
            BuildConfig.APPLICATION_ID == "${ComponentConfig.ORIGINAL_APP_ID}.debug")
    }

    @Test fun `notification settings target the installed variant rather than the previous app`() {
        val intent = getNotificationSettingsIntent(BuildConfig.APPLICATION_ID)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(BuildConfig.APPLICATION_ID, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
