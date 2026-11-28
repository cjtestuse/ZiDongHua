package com.xm.zidonghua.core.ui.typography

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class InterfaceDisplaySettingsTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    @Before fun setup() { clear() }
    @After fun cleanup() { clear() }
    private fun clear() { app.getSharedPreferences(InterfaceDisplaySettings.FILE, 0).edit().clear().commit() }

    @Test fun `portrait defaults standard landscape defaults smaller and choices persist independently`() {
        assertEquals(InterfaceTextSizes(), InterfaceDisplaySettings(app).read())
        val sizes = InterfaceTextSizes(InterfaceTextSize.LARGE, InterfaceTextSize.STANDARD)
        InterfaceDisplaySettings(app).write(sizes)
        assertEquals(sizes, InterfaceDisplaySettings(app).read())
        assertEquals(InterfaceTextSize.LARGE, sizes.forOrientation(Configuration.ORIENTATION_PORTRAIT))
        assertEquals(InterfaceTextSize.STANDARD, sizes.forOrientation(Configuration.ORIENTATION_LANDSCAPE))
    }

    @Test fun `nested UI contexts use the system font setting once and preserve density and pixel dimensions`() {
        val systemResources = app.createConfigurationContext(Configuration(app.resources.configuration).apply { fontScale = 1.6f }).resources
        val system = object : ContextWrapper(app) {
            override fun getResources(): Resources = systemResources
            override fun getApplicationContext(): Context = this
        }
        val first = system.withInterfaceTextSize(Configuration.ORIENTATION_LANDSCAPE)
        val parent = object : ContextWrapper(first) { override fun getApplicationContext(): Context = system }
        val nested = parent.withInterfaceTextSize(Configuration.ORIENTATION_LANDSCAPE)
        assertEquals(1.4f, first.resources.configuration.fontScale, 0.001f)
        assertEquals(1.4f, nested.resources.configuration.fontScale, 0.001f)
        assertEquals(app.resources.displayMetrics.densityDpi, nested.resources.displayMetrics.densityDpi)
        assertEquals(app.resources.displayMetrics.widthPixels, nested.resources.displayMetrics.widthPixels)
        assertEquals(app.resources.displayMetrics.heightPixels, nested.resources.displayMetrics.heightPixels)
        assertEquals(1f, app.resources.configuration.fontScale, 0.001f)
    }

    @Test fun `text scaling on persistent menus is reversible without compounding or altering view coordinates`() {
        val root = LinearLayout(app)
        val text = TextView(app).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); TextViewCompat.setLineHeight(this, 24) }
        root.addView(text)
        val controller = InterfaceTextSizeController(listOf(root))
        val small = app.withInterfaceTextSize(Configuration.ORIENTATION_LANDSCAPE)
        val large = app.withInterfaceTextSize(Configuration.ORIENTATION_PORTRAIT, InterfaceTextSizes(portrait = InterfaceTextSize.LARGE))
        repeat(3) {
            controller.apply(small)
            assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, small.resources.displayMetrics), text.textSize, 0.01f)
            controller.apply(large)
            assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, large.resources.displayMetrics), text.textSize, 0.01f)
        }
        controller.apply(app.withInterfaceTextSize(Configuration.ORIENTATION_PORTRAIT))
        assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, app.resources.displayMetrics), text.textSize, 0.01f)
        controller.release()
    }

    @Test fun `configuration input keeps the form visible instead of requesting fullscreen keyboard extraction`() {
        val context = androidx.appcompat.view.ContextThemeWrapper(
            app.withInterfaceTextSize(Configuration.ORIENTATION_LANDSCAPE), com.xm.zidonghua.core.ui.R.style.AppTheme,
        )
        val input = com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputBinding.inflate(
            android.view.LayoutInflater.from(context),
        ).textField
        assertTrue(input.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN != 0)
        assertTrue(input.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI != 0)
    }
}
