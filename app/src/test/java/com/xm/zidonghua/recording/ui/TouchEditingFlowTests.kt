package com.xm.zidonghua.recording.ui

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.xm.zidonghua.R
import com.xm.zidonghua.feature.smart.config.ui.action.touch.TouchGestureEditor as TouchGestureEditor
import com.xm.zidonghua.core.base.gesture.*
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, qualifiers = "w320dp-h640dp-mdpi")
class TouchEditingFlowTests {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
    private fun gesture() = TouchGesture(listOf(
        TouchStroke(0, listOf(TouchPoint(0, 30f, 50f), TouchPoint(100, 50f, 60f))),
        TouchStroke(1, listOf(TouchPoint(0, 80f, 50f), TouchPoint(100, 100f, 60f))),
    ))
    @Suppress("UNCHECKED_CAST") private fun <T> field(dialog: Any, name: String): T =
        dialog.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(dialog) as T
    private fun editor(onConfirm: (TouchGesture) -> Unit = {}): Pair<TouchGestureEditor, View> {
        val editor = TouchGestureEditor(context, gesture(), onConfirm, {}, {})
        return editor to editor.createView()
    }
    private fun View.descendants(): List<View> = listOf(this) + if (this is ViewGroup)
        (0 until childCount).flatMap { getChildAt(it).descendants() } else emptyList()

    @Test fun `all technical settings are behind one inline disclosure and remain available`() {
        val (dialog, root) = editor()
        val section = field<LinearLayout>(dialog, "advancedSection")
        assertEquals(View.GONE, section.visibility)
        val toggle = root.descendants().filterIsInstance<MaterialButton>().single { it.text == context.getString(com.xm.zidonghua.feature.smart.config.R.string.recording_touch_advanced) }
        toggle.performClick()
        assertEquals(View.VISIBLE, section.visibility)
        assertTrue(section.descendants().contains(field<TextInputEditText>(dialog, "x")))
        toggle.performClick()
        assertEquals(View.GONE, section.visibility)
        assertTrue(section.descendants().contains(field<TextInputEditText>(dialog, "dx")))
    }

    @Test fun `switching contacts keeps valid pending point edits and save applies the whole transform once`() {
        var saved: TouchGesture? = null
        val (dialog, root) = editor { saved = it }
        field<TextInputEditText>(dialog, "x").setText("35")
        val contacts = field<MaterialAutoCompleteTextView>(dialog, "contacts")
        contacts.onItemClickListener.onItemClick(null, null, 1, 0)
        assertEquals(35f, field<TouchGesture>(dialog, "gesture").strokes[0].points[0].x)
        assertEquals(1, field<Int>(dialog, "contactIndex"))
        field<TextInputEditText>(dialog, "dx").setText("10")
        assertTrue(dialog.flushPending())
        val result = checkNotNull(saved)
        assertEquals(45f, result.strokes[0].points[0].x)
        assertEquals(90f, result.strokes[1].points[0].x)
    }

    @Test fun `invalid pending values block selection changes and remain editable for correction`() {
        val (dialog, _) = editor()
        val input = field<TextInputEditText>(dialog, "x")
        input.setText("-1")
        val contacts = field<MaterialAutoCompleteTextView>(dialog, "contacts")
        contacts.onItemClickListener.onItemClick(null, null, 1, 0)
        assertEquals(0, field<Int>(dialog, "contactIndex"))
        assertEquals("-1", input.text.toString())
        assertEquals(gesture(), field<TouchGesture>(dialog, "gesture"))
        input.setText("40")
        val points = field<MaterialAutoCompleteTextView>(dialog, "points")
        points.onItemClickListener.onItemClick(null, null, 1, 0)
        assertEquals(1, field<Int>(dialog, "pointIndex"))
        assertEquals(40f, field<TouchGesture>(dialog, "gesture").strokes[0].points[0].x)
        assertEquals(context.getString(com.xm.zidonghua.feature.smart.config.R.string.recording_touch_point, 2, 100L), points.text.toString())
    }

    @Test fun `advanced touch fields identify mandatory values and show empty numeric errors without applying the gesture`() {
        val (dialog,root)=editor()
        val input=field<TextInputEditText>(dialog,"x")
        val layout=root.descendants().filterIsInstance<TextInputLayout>().single {it.editText===input}
        assertFalse(layout.hint.toString().contains(context.getString(com.xm.zidonghua.core.ui.R.string.field_requirement_required)))
        input.setText("")
        assertTrue(layout.hint.toString().contains(context.getString(com.xm.zidonghua.core.ui.R.string.field_requirement_required)))
        assertNotNull(layout.error)
        assertEquals(gesture(),field<TouchGesture>(dialog,"gesture"))
        assertFalse(dialog.flushPending())
        assertEquals(View.VISIBLE,field<LinearLayout>(dialog,"advancedSection").visibility)
        input.setText("40")
        assertNull(layout.error)
        assertFalse(layout.hint.toString().contains(context.getString(com.xm.zidonghua.core.ui.R.string.field_requirement_required)))
        assertTrue(dialog.flushPending())
    }
}
