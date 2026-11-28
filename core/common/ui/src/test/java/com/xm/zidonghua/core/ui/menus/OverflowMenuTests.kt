package com.xm.zidonghua.core.ui.menus


import android.view.View
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class OverflowMenuTests {
    private lateinit var activity: ActivityController<AppCompatActivity>
    private lateinit var container: FrameLayout
    private lateinit var anchor: MaterialButton

    @Before fun setup() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.get().setTheme(R.style.AppTheme)
        activity.setup().visible()
        container = FrameLayout(activity.get())
        anchor = MaterialButton(activity.get()).apply { text = "More" }
        container.addView(anchor, FrameLayout.LayoutParams(48, 48))
        activity.get().setContentView(container)
        container.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        container.layout(0, 0, 360, 720)
    }
    @After fun cleanup() { activity.pause().stop().destroy() }

    @Test fun `selection closes menu before invoking exactly one action`() {
        var selected = 0
        val menu = checkNotNull(anchor.showOverflowMenu(listOf(
            OverflowMenuAction(android.R.string.copy) {
                assertNull(anchor.getTag(R.id.tag_overflow_menu))
                selected++
            },
        )))
        assertEquals(Gravity.END, menu.gravity)
        assertEquals(0, selected)
        menu.menu.performIdentifierAction(1, 0)
        assertEquals(1, selected)
        assertNull(anchor.getTag(R.id.tag_overflow_menu))
    }

    @Test fun `dismiss and disabled choices cannot execute an action`() {
        var selected = 0
        val menu = checkNotNull(anchor.showOverflowMenu(listOf(
            OverflowMenuAction(android.R.string.copy, enabled = false) { selected++ },
        )))
        assertFalse(menu.menu.getItem(0).isEnabled)
        menu.menu.performIdentifierAction(1, 0)
        menu.dismiss()
        assertEquals(0, selected)
    }

    @Test fun `opening again dismisses previous menu and preserves the new menu`() {
        val actions = listOf(OverflowMenuAction(android.R.string.copy) {})
        val first = checkNotNull(anchor.showOverflowMenu(actions))
        val second = checkNotNull(anchor.showOverflowMenu(actions))
        assertNotSame(first, second)
        assertSame(second, anchor.getTag(R.id.tag_overflow_menu))
        first.dismiss()
        assertSame(second, anchor.getTag(R.id.tag_overflow_menu))
        second.dismiss()
        assertNull(anchor.getTag(R.id.tag_overflow_menu))
    }

    @Test fun `detaching an overlay anchor dismisses its popup`() {
        anchor.showOverflowMenu(listOf(OverflowMenuAction(android.R.string.copy) {}))
        assertNotNull(anchor.getTag(R.id.tag_overflow_menu))
        container.removeView(anchor)
        assertNull(anchor.getTag(R.id.tag_overflow_menu))
    }

    @Test fun `hidden disabled and detached anchors never open a menu`() {
        val actions = listOf(OverflowMenuAction(android.R.string.copy) {})
        anchor.visibility = View.GONE
        assertNull(anchor.showOverflowMenu(actions))
        anchor.visibility = View.VISIBLE; anchor.isEnabled = false
        assertNull(anchor.showOverflowMenu(actions))
        anchor.isEnabled = true; container.removeView(anchor)
        assertNull(anchor.showOverflowMenu(actions))
    }
    @Test
    @Config(sdk = [24, 29])
    fun `editor delete is a direct toolbar icon and retains the original callback`() {
        val binding = IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(activity.get()))
        val toolbar = binding.buttonDelete.apply { visibility = View.VISIBLE }
        container.addView(binding.root)
        var deleted = 0
        toolbar.setOnClickListener { deleted++ }
        assertTrue(toolbar.text.isNullOrBlank())
        assertEquals(activity.get().getString(R.string.toolbar_delete), toolbar.contentDescription)
        assertNotNull(toolbar.icon)
        assertTrue(toolbar.performClick())
        assertEquals(1, deleted)
        assertNull(toolbar.getTag(R.id.tag_overflow_menu))
        toolbar.isEnabled = false
        tapDisabledButton(toolbar)
        assertNull(toolbar.getTag(R.id.tag_overflow_menu))
        assertEquals(1, deleted)
    }

    @Test fun `editor exposes copy clear and save directly with live enabled states`() {
        val header = IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(activity.get()))
        val floating = com.xm.zidonghua.core.ui.databinding.IncludeFloatingActionButtonsBinding.inflate(LayoutInflater.from(activity.get()))
        container.addView(header.root); container.addView(floating.root)
        val actions = com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions(header, floating)
        var creates = 0; var records = 0; var copies = 0; var clears = 0; var saves = 0
        actions.show(
            create = com.xm.zidonghua.core.ui.bindings.buttons.QuickAction(R.string.content_desc_add_button) { creates++ },
            copy = com.xm.zidonghua.core.ui.bindings.buttons.QuickAction(R.string.copy_selected, false) { copies++ },
            record = com.xm.zidonghua.core.ui.bindings.buttons.QuickAction(R.string.quick_action_record) { records++ },
            clear = com.xm.zidonghua.core.ui.bindings.buttons.QuickAction(R.string.configuration_clear) { clears++ },
            save = com.xm.zidonghua.core.ui.bindings.buttons.QuickAction(R.string.product_ui_save) { saves++ },
        )
        floating.primary.performClick(); floating.buttonRecord.performClick(); header.buttonSave.performClick()
        assertEquals(1, creates); assertEquals(1, records); assertEquals(1, saves)
        assertEquals(View.VISIBLE, header.buttonSave.visibility)
        val headerButtons = listOf(header.buttonCopy, header.buttonDelete, header.buttonSave)
        assertTrue(headerButtons.all { it.visibility == View.VISIBLE && it.icon != null && !it.contentDescription.isNullOrBlank() })
        assertTrue(header.buttonDelete.text.isNullOrBlank())
        assertFalse(header.buttonCopy.isEnabled)
        assertEquals(activity.get().getString(R.string.configuration_clear), header.buttonDelete.contentDescription)
        header.buttonCopy.performClick()
        header.buttonDelete.performClick()
        assertEquals(1, clears); assertEquals(0, copies)
        actions.copyEnabled = true
        assertTrue(header.buttonCopy.isEnabled)
        header.buttonCopy.performClick()
        assertEquals(1, copies)
        actions.clearEnabled = false
        assertFalse(header.buttonDelete.isEnabled)
        header.buttonDelete.performClick()
        assertEquals(1, clears)
        floating.root.isEnabled = false
        header.buttonCopy.performClick()
        assertEquals(1, copies)
        floating.root.isEnabled = true
        assertTrue(headerButtons.all { it.getTag(R.id.tag_overflow_menu) == null })
        actions.setSaving(true)
        assertEquals(View.VISIBLE, header.saveProgress.visibility); assertNull(header.buttonSave.icon)
        actions.setSaving(false)
        assertEquals(View.GONE, header.saveProgress.visibility); assertNotNull(header.buttonSave.icon)
        actions.hide()
        assertEquals(View.GONE, floating.root.visibility)
        assertEquals(View.GONE, header.buttonCopy.visibility)
        assertEquals(View.GONE, header.buttonDelete.visibility)
        header.buttonCopy.performClick(); header.buttonDelete.performClick()
        assertEquals(1, copies); assertEquals(1, clears)
        assertEquals(View.VISIBLE, header.buttonSave.visibility)
    }

    @Test fun `page changes cannot replace the dialog owned save action`() {
        val header = IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(activity.get()))
        val floating = com.xm.zidonghua.core.ui.databinding.IncludeFloatingActionButtonsBinding.inflate(LayoutInflater.from(activity.get()))
        val actions = com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions(header, floating)
        var saved = 0
        header.buttonSave.setOnClickListener { saved++ }
        header.buttonSave.isEnabled = true
        repeat(3) {
            actions.show(create = com.xm.zidonghua.core.ui.bindings.buttons.QuickAction(R.string.content_desc_add_button) {},
                copy = com.xm.zidonghua.core.ui.bindings.buttons.QuickAction(R.string.copy_selected) {})
            header.buttonSave.performClick()
            actions.hide() // switch from rule list to scene settings
            header.buttonSave.performClick()
        }
        assertEquals(6, saved)
    }

    @Test fun `compact header keeps secondary actions alongside save on a narrow phone`() {
        val binding = IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(activity.get()))
        container.addView(binding.root)
        binding.dialogTitle.text = "A very long rule or scenario title that must be ellipsized"
        val density = activity.get().resources.displayMetrics.density
        val buttons = listOf(binding.buttonDebug, binding.buttonCopy, binding.buttonDelete, binding.buttonSave)
        buttons.forEach { it.visibility = View.VISIBLE }
        binding.root.measure(View.MeasureSpec.makeMeasureSpec((320*density).toInt(),View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((240*density).toInt(),View.MeasureSpec.AT_MOST))
        binding.root.layout(0,0,binding.root.measuredWidth,binding.root.measuredHeight)
        fun rect(v:View)=android.graphics.Rect(0,0,v.width,v.height).also {binding.root.offsetDescendantRectToMyCoords(v,it)}
        val title=rect(binding.dialogTitle);val save=rect(binding.buttonSave)
        assertTrue(title.right<=save.left);assertTrue(title.width()>0)
        assertTrue(title.left>=rect(binding.buttonDismiss).right)
        for(button in buttons) {
            assertTrue(button.width>=48*density && button.height>=48*density)
            val bounds=rect(button)
            assertTrue(bounds.left>=0 && bounds.right<=binding.root.width && bounds.bottom<=binding.root.height)
            if(button==binding.buttonSave) assertFalse(button.text.isNullOrBlank())
            else assertTrue(button.text.isNullOrBlank())
            assertFalse(button.contentDescription.isNullOrBlank())
        }
        for(i in buttons.indices) for(j in i+1 until buttons.size)
            assertFalse("Actions overlap",android.graphics.Rect.intersects(rect(buttons[i]),rect(buttons[j])))
        assertTrue(title.right<=rect(binding.buttonDelete).left)
        assertEquals(save.centerY(),rect(binding.buttonDelete).centerY())
        assertEquals(save.centerY(),rect(binding.buttonCopy).centerY())
        assertEquals(save.centerY(),rect(binding.buttonDebug).centerY())
    }

    private fun tapDisabledButton(button: View) {
        // performClick() is a programmatic invocation; exercise actual disabled touch handling.
        button.layout(0, 0, 64, 48)
        val now = android.os.SystemClock.uptimeMillis()
        for ((offset, action) in listOf(0L to android.view.MotionEvent.ACTION_DOWN,
            100L to android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(now, now + offset, action, 32f, 24f, 0)
            button.dispatchTouchEvent(event)
            event.recycle()
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

}
