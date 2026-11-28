package com.xm.zidonghua.core.ui.views

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class, qualifiers = "mdpi")
class AdaptiveFormRowTests {
    private fun row(width: Int, landscape: Boolean, fontScale: Float = 1f, forceVertical: Boolean = false): AdaptiveFormRow {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            this.fontScale = fontScale
        })
        return AdaptiveFormRow(context).apply {
            this.forceVertical = forceVertical
            repeat(2) { addView(TextView(context).apply { text = "Field"; minHeight = 48 }, LinearLayout.LayoutParams(-1, -2)) }
            measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            layout(0, 0, measuredWidth, measuredHeight)
        }
    }

    @Test fun `landscape short fields share available width with nonoverlapping touch targets`() {
        val row = row(480, true)
        assertEquals(LinearLayout.HORIZONTAL, row.orientation)
        assertTrue(row.getChildAt(0).right < row.getChildAt(1).left)
        assertTrue(row.getChildAt(0).height >= 48)
        assertTrue(row.getChildAt(1).right <= row.width)
    }

    @Test fun `portrait narrow windows enlarged fonts and long text keep one column`() {
        for (row in listOf(row(480, false), row(300, true), row(480, true, 1.6f), row(480, true, forceVertical = true))) {
            assertEquals(LinearLayout.VERTICAL, row.orientation)
            assertTrue(row.getChildAt(0).bottom < row.getChildAt(1).top)
        }
    }
}
