package com.xm.zidonghua.settings

import android.app.Application
import android.os.Looper
import android.view.ViewGroup
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.typography.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class InterfaceTextSizeDialogTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val store = InterfaceDisplaySettings(app)
    private lateinit var host: org.robolectric.android.controller.ActivityController<FragmentActivity>
    @Before fun setup() {
        store.write(InterfaceTextSizes())
        host = Robolectric.buildActivity(FragmentActivity::class.java)
        host.get().setTheme(R.style.AppTheme)
        host.setup().visible()
    }
    @After fun cleanup() { host.pause().stop().destroy(); store.write(InterfaceTextSizes()) }
    private fun open(): AlertDialog {
        InterfaceTextSizeDialog().showNow(host.get().supportFragmentManager, InterfaceTextSizeDialog.TAG)
        shadowOf(Looper.getMainLooper()).idle()
        return (host.get().supportFragmentManager.findFragmentByTag(InterfaceTextSizeDialog.TAG) as InterfaceTextSizeDialog).requireDialog() as AlertDialog
    }
    private fun choices(dialog: AlertDialog, id: Int) = dialog.findViewById<ViewGroup>(id)!!.findViewById<RadioGroup>(R.id.choices)

    @Test fun `previews reflect separate choices and cancel leaves preferences unchanged`() {
        val dialog = open()
        choices(dialog, R.id.portrait).check(R.id.size_large)
        val portrait = dialog.findViewById<ViewGroup>(R.id.portrait)!!.findViewById<TextView>(R.id.preview_body)
        val landscape = dialog.findViewById<ViewGroup>(R.id.landscape)!!.findViewById<TextView>(R.id.preview_body)
        assertTrue(portrait.textSize > landscape.textSize)
        assertEquals(InterfaceTextSizes(), store.read())
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(InterfaceTextSizes(), store.read())
    }

    @Test fun `apply writes both choices and restore changes only the draft until applied`() {
        val dialog = open()
        choices(dialog, R.id.portrait).check(R.id.size_large)
        choices(dialog, R.id.landscape).check(R.id.size_standard)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val saved = InterfaceTextSizes(InterfaceTextSize.LARGE, InterfaceTextSize.STANDARD)
        assertEquals(saved, store.read())
        val reset = open()
        reset.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        assertEquals(saved, store.read())
        assertEquals(R.id.size_standard, choices(reset, R.id.portrait).checkedRadioButtonId)
        assertEquals(R.id.size_small, choices(reset, R.id.landscape).checkedRadioButtonId)
        reset.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(InterfaceTextSizes(), store.read())
    }

    @Test fun `activity recreation retains unapplied choices without writing them`() {
        choices(open(), R.id.landscape).check(R.id.size_large)
        host.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        val restored = (host.get().supportFragmentManager.findFragmentByTag(InterfaceTextSizeDialog.TAG) as InterfaceTextSizeDialog).requireDialog() as AlertDialog
        assertEquals(R.id.size_large, choices(restored, R.id.landscape).checkedRadioButtonId)
        assertEquals(R.id.size_standard, choices(restored, R.id.portrait).checkedRadioButtonId)
        assertEquals(InterfaceTextSizes(), store.read())
    }

    @Test fun `restored portrait draft cannot be overwritten by landscape radio state`() {
        choices(open(), R.id.portrait).check(R.id.size_large)
        host.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        val restored = (host.get().supportFragmentManager.findFragmentByTag(InterfaceTextSizeDialog.TAG) as InterfaceTextSizeDialog).requireDialog() as AlertDialog
        assertEquals(R.id.size_large, choices(restored, R.id.portrait).checkedRadioButtonId)
        assertEquals(R.id.size_small, choices(restored, R.id.landscape).checkedRadioButtonId)
        assertEquals(InterfaceTextSizes(), store.read())
    }
}
