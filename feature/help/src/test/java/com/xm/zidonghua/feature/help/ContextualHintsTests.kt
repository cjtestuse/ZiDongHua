package com.xm.zidonghua.feature.help

import android.content.Context
import androidx.appcompat.app.AlertDialog
import android.os.Looper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.viewpager2.widget.ViewPager2
import com.xm.zidonghua.core.base.PreferencesDataStore
import com.xm.zidonghua.core.ui.utils.getAppThemeContext
import com.google.android.material.checkbox.MaterialCheckBox
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ContextualHintsTests {
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var repository: TipsRepository

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext<Context>().getAppThemeContext(R.style.AppTheme)
        repository = TipsRepository(dispatcher, TipsStateDataSource(
            PreferencesDataStore(context, dispatcher, UUID.randomUUID().toString()),
        ))
    }

    @Test fun `each contextual hint is initially available`() = runTest(dispatcher) {
        Tip.entries.forEach { assertTrue(repository.shouldShowTip(it).first()) }
    }

    @Test fun `hiding one hint does not hide the other hints`() = runTest(dispatcher) {
        repository.dontShowTipAgain(Tip.STOP_WITH_VOLUME_DOWN)
        assertFalse(repository.shouldShowTip(Tip.STOP_WITH_VOLUME_DOWN).first())
        assertTrue(repository.shouldShowTip(Tip.IMAGE_CAPTURE).first())
    }

    @Test fun `stop hint dismissal calls the existing continuation exactly once`() {
        var dismissals = 0
        val dialog = context.createStopWithVolumeDownTipDialog(repository) { dismissals++ }
        dialog.show()
        assertEquals(0, dismissals)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, dismissals)
    }

    @Test fun `stop hint defaults to showing again`() = runTest(dispatcher) {
        val dialog = context.createStopWithVolumeDownTipDialog(repository, null)
        dialog.show()
        assertFalse(dialog.findViewById<MaterialCheckBox>(R.id.button_dont_show_again)!!.isChecked)
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(repository.shouldShowTip(Tip.STOP_WITH_VOLUME_DOWN).first())
    }

    @Test fun `stop hint checkbox persists the explicit choice`() = runTest(dispatcher) {
        val dialog = context.createStopWithVolumeDownTipDialog(repository, null)
        dialog.show()
        dialog.findViewById<MaterialCheckBox>(R.id.button_dont_show_again)!!.performClick()
        assertTrue(dialog.findViewById<MaterialCheckBox>(R.id.button_dont_show_again)!!.isChecked)
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(repository.shouldShowTip(Tip.STOP_WITH_VOLUME_DOWN).first())
    }

    @Test fun `capture help retains three pages and dismiss continuation`() {
        var dismissed = false
        val dialog = context.createHelpSlideshowDialog(HelpSlideshow.Type.IMAGE_CONDITION_CAPTURE,
            onDismissed = { dismissed = true })!!
        dialog.show()
        assertEquals(3, dialog.findViewById<ViewPager2>(R.id.view_pager)!!.adapter!!.itemCount)
        assertEquals(context.getString(R.string.button_text_help_next), dialog.findViewById<TextView>(R.id.button_next)!!.text)
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dismissed)
    }

    @Test fun `image area help still opens the existing selected page`() {
        val dialog = context.createHelpSlideshowDialog(HelpSlideshow.Type.IMAGE_CONDITION_DETECTION_AREA,
            pageIndex = 1, onDismissed = null)!!
        dialog.show()
        assertEquals(1, dialog.findViewById<ViewPager2>(R.id.view_pager)!!.adapter!!.itemCount)
        assertEquals(context.getString(R.string.button_text_help_close), dialog.findViewById<TextView>(R.id.button_next)!!.text)
        dialog.findViewById<TextView>(R.id.button_next)!!.performClick()
        assertFalse(dialog.isShowing)
    }

    @Test fun `text and number area explanations keep their original page counts`() {
        listOf(HelpSlideshow.Type.TEXT_CONDITION_DETECTION_AREA to 2,
            HelpSlideshow.Type.NUMBER_CONDITION_DETECTION_AREA to 1).forEach { (type, count) ->
            val dialog = context.createHelpSlideshowDialog(type, onDismissed = null)!!
            dialog.show()
            assertEquals(count, dialog.findViewById<ViewPager2>(R.id.view_pager)!!.adapter!!.itemCount)
            dialog.dismiss()
        }
    }

    @Test fun `invalid help page is rejected without a dialog`() {
        assertNull(context.createHelpSlideshowDialog(HelpSlideshow.Type.IMAGE_CONDITION_CAPTURE,
            pageIndex = 3, onDismissed = null))
    }

    @Test fun `every retained help text and image can be resolved`() {
        HelpSlideshow.Type.entries.forEach { type ->
            val help = type.toHelpSlideshow()
            assertTrue(context.getString(help.nameRes).isNotBlank())
            help.slideshowItems.forEach { page ->
                assertTrue(context.getString(page.textRes).isNotBlank())
                assertNotNull(context.getDrawable(page.imageRes))
            }
        }
    }
}
