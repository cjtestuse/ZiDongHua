package com.xm.zidonghua.core.display

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [24, 29], application = Application::class)
class DisplayInsetsFallbackTests {
    @Test fun `legacy displays without cutouts retain system bar insets`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val insets = DisplayConfigManager(context).displayConfig.safeDrawingInsets
        fun dimension(name: String): Int {
            val id = context.resources.getIdentifier(name, "dimen", "android")
            return if (id == 0) 0 else context.resources.getDimensionPixelSize(id)
        }
        assertEquals(0, insets.left)
        assertEquals(0, insets.right)
        assertTrue(insets.top >= dimension("status_bar_height"))
        assertTrue(insets.bottom >= dimension("navigation_bar_height"))
    }
}
