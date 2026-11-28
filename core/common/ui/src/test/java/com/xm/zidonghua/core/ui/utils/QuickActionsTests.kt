package com.xm.zidonghua.core.ui.utils

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.bindings.buttons.QuickAction
import com.xm.zidonghua.core.ui.bindings.buttons.setActions
import com.xm.zidonghua.core.ui.bindings.dialogs.setup
import com.xm.zidonghua.core.ui.bindings.lists.reserveFloatingActionsSpace
import com.xm.zidonghua.core.ui.databinding.IncludeFloatingActionButtonsBinding
import com.xm.zidonghua.core.ui.databinding.IncludeDialogSearchTopBarBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[24,29], application=Application::class)
class QuickActionsTests {
    private val context get() = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
    @Test fun `creation and recording remain visible and execute directly once`() {
        val binding = IncludeFloatingActionButtonsBinding.inflate(LayoutInflater.from(context))
        var creates=0; var records=0
        binding.setActions(QuickAction(R.string.content_desc_add_button) { creates++ },
            QuickAction(R.string.quick_action_record) { records++ })
        binding.root.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        binding.root.layout(0, 0, binding.root.measuredWidth, binding.root.measuredHeight)
        val buttons = listOf(binding.primary, binding.buttonRecord)
        assertEquals(1, buttons.map { it.measuredWidth }.distinct().size)
        assertEquals(1, buttons.map { it.measuredHeight }.distinct().size)
        assertTrue(binding.primary.measuredWidth >= (104 * context.resources.displayMetrics.density).toInt())
        assertFalse(binding.primary.text.isNullOrBlank());assertFalse(binding.buttonRecord.text.isNullOrBlank())
        assertEquals((56 * context.resources.displayMetrics.density).toInt(), binding.primary.measuredHeight)
        val gap = (8 * context.resources.displayMetrics.density).toInt()
        assertEquals(gap, binding.primary.top - binding.buttonRecord.bottom)
        assertEquals(binding.primary.width, binding.buttonRecord.width)
        val list = androidx.recyclerview.widget.RecyclerView(context)
        list.reserveFloatingActionsSpace(binding.root)
        assertEquals(binding.root.measuredHeight, list.paddingBottom)
        for (button in buttons) {
            assertEquals(View.VISIBLE, button.visibility); button.performClick()
            assertNull(button.getTag(R.id.tag_overflow_menu))
        }
        assertEquals(1,creates);assertEquals(1,records)
    }
    @Test fun `disabled recording cannot run and unsupported recording leaves one creation button`() {
        val binding = IncludeFloatingActionButtonsBinding.inflate(LayoutInflater.from(context))
        var records=0
        binding.setActions(QuickAction(R.string.content_desc_add_button) {},
            record=QuickAction(R.string.quick_action_record, false) { records++ })
        binding.buttonRecord.performClick();assertEquals(0,records)
        binding.buttonRecord.isEnabled=true;binding.buttonRecord.performClick();assertEquals(1,records)
        binding.setActions(QuickAction(R.string.content_desc_add_button) {})
        assertEquals(View.GONE,binding.buttonRecord.visibility)
        binding.buttonRecord.performClick();assertEquals(1,records)
    }
    @Test fun `copy confirmation stays available during search`() {
        val binding = IncludeDialogSearchTopBarBinding.inflate(LayoutInflater.from(context))
        binding.setup(R.string.copy_selected, R.string.copy_selected)
        var copies=0;binding.buttonCopy.setOnClickListener { copies++ }
        binding.buttonSearchCancel.performClick()
        assertEquals(View.VISIBLE,binding.searchEdit.visibility)
        assertEquals(View.VISIBLE,binding.buttonCopy.visibility)
        binding.buttonCopy.performClick();assertEquals(1,copies)
        binding.buttonSearchCancel.performClick()
        assertEquals(View.VISIBLE,binding.dialogTitle.visibility)
        assertEquals(View.GONE,binding.searchEdit.visibility)
    }

    @Test
    @Config(qualifiers="w568dp-h320dp-land")
    fun `landscape inline creation footer leaves the full list width available`() {
        val parent = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val list = com.xm.zidonghua.core.ui.databinding.IncludeLoadableListBinding.inflate(LayoutInflater.from(context))
        val actions = IncludeFloatingActionButtonsBinding.inflate(LayoutInflater.from(context))
        parent.addView(list.root, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        parent.addView(actions.root, android.widget.LinearLayout.LayoutParams(-1, -2))
        actions.setActions(QuickAction(R.string.content_desc_add_button) {}, QuickAction(R.string.quick_action_record) {})
        actions.root.visibility = View.VISIBLE
        list.empty.visibility = View.VISIBLE
        list.emptySecondary.visibility = View.VISIBLE
        list.emptyText.text = "No rules yet"
        list.emptySecondaryText.text = "Use the bottom-right buttons to add or record rules, or the top button to copy them. Add actions to run directly, or add start conditions."
        list.list.reserveFloatingActionsSpace(actions.root, inlineActions = true)
        val density = context.resources.displayMetrics.density
        val width = (320 * density).toInt(); val height = (260 * density).toInt()
        parent.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, width, height)
        fun bounds(view: View) = android.graphics.Rect().also {
            view.getDrawingRect(it); parent.offsetDescendantRectToMyCoords(view, it)
        }
        val description = bounds(list.emptySecondaryText)
        val buttons = bounds(actions.root)
        assertTrue(description.right <= width)
        assertTrue(bounds(list.root).bottom <= buttons.top)
        assertTrue(description.left >= 0 && description.top >= 0 && description.bottom <= height)
        assertFalse(android.graphics.Rect.intersects(description, buttons))
    }
}
