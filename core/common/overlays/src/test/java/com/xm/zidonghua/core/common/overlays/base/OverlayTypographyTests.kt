package com.xm.zidonghua.core.common.overlays.base

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.typography.InterfaceDisplaySettings
import com.xm.zidonghua.core.ui.typography.InterfaceTextSizes
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class OverlayTypographyTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    @After fun cleanup() { InterfaceDisplaySettings(app).write(InterfaceTextSizes()) }

    @Test fun `rotation refreshes typography and compact resources without compounding font scale or replacing window token owner`() {
        InterfaceDisplaySettings(app).write(InterfaceTextSizes())
        val manager = mockk<WindowManager>()
        val origin = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? = if (name == Context.WINDOW_SERVICE) manager else super.getSystemService(name)
        }
        val portrait = newOverlayContext(origin, R.style.AppTheme) { Configuration.ORIENTATION_PORTRAIT }
        val landscape = newOverlayContext(portrait, null) { Configuration.ORIENTATION_LANDSCAPE }
        val restored = newOverlayContext(landscape, null) { Configuration.ORIENTATION_PORTRAIT }
        assertEquals(1f, portrait.resources.configuration.fontScale, 0.001f)
        assertEquals(0.875f, landscape.resources.configuration.fontScale, 0.001f)
        assertEquals(1f, restored.resources.configuration.fontScale, 0.001f)
        assertSame(manager, landscape.getSystemService(Context.WINDOW_SERVICE))
        assertSame(manager, restored.getSystemService(Context.WINDOW_SERVICE))
        val density = app.resources.displayMetrics.density
        assertEquals((48 * density).toInt(), landscape.resources.getDimensionPixelSize(R.dimen.form_field_height))
        assertEquals((56 * density).toInt(), restored.resources.getDimensionPixelSize(R.dimen.form_field_height))
        assertEquals(app.resources.displayMetrics.densityDpi, landscape.resources.displayMetrics.densityDpi)
    }

    @Test fun `a child overlay uses current system resources rather than its parent snapshot`() {
        val parent = newOverlayContext(app, R.style.AppTheme) { Configuration.ORIENTATION_LANDSCAPE }
        val original = Configuration(app.resources.configuration)
        try {
            @Suppress("DEPRECATION")
            app.resources.updateConfiguration(Configuration(original).apply {
                fontScale = 1.5f; screenWidthDp = 800; screenHeightDp = 320
            }, app.resources.displayMetrics)
            val child = newOverlayContext(parent, null) { Configuration.ORIENTATION_LANDSCAPE }
            assertEquals(1.5f * 0.875f, child.resources.configuration.fontScale, 0.001f)
            assertEquals(800, child.resources.configuration.screenWidthDp)
            assertEquals(320, child.resources.configuration.screenHeightDp)
        } finally {
            @Suppress("DEPRECATION")
            app.resources.updateConfiguration(original, app.resources.displayMetrics)
        }
    }
}
