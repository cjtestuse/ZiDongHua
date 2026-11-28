package com.xm.zidonghua.ui

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.google.android.material.textfield.TextInputLayout
import com.xm.zidonghua.core.ui.bindings.dialogs.setup
import com.xm.zidonghua.core.ui.bindings.buttons.setup
import java.io.File
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Populated forms and measured bounds, beyond merely checking that XML inflates. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = MaterialUiTestApplication::class, qualifiers = "w320dp-h640dp-mdpi")
class UiPageGeometryTests {
    private fun context(large: Boolean): ContextThemeWrapper {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val config = Configuration(app.resources.configuration).apply {
            fontScale = if (large) 1.3f else 1f
            setLocale(Locale.SIMPLIFIED_CHINESE)
        }
        return ContextThemeWrapper(app.createConfigurationContext(config), R.style.ScenarioConfigTheme)
    }

    private fun View.name(): String = if (id == View.NO_ID) javaClass.simpleName
        else runCatching { resources.getResourceEntryName(id) }.getOrDefault(javaClass.simpleName)
    private fun View.descendants(): List<View> = listOf(this) +
        if (this is ViewGroup) children.flatMap { it.descendants() }.toList() else emptyList()
    private fun View.visibleIn(root: View): Boolean {
        var current: View? = this
        while (current != null) {
            if (current.visibility != View.VISIBLE) return false
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }
    private fun bounds(root: ViewGroup, view: View): Rect = Rect(0, 0, view.width, view.height).also {
        root.offsetDescendantRectToMyCoords(view, it)
    }
    private fun populate(root: View) {
        for (view in root.descendants()) {
            // Review the complete disclosure content as well as the runtime collapsed default.
            if (view.name() in listOf("execution_options_content", "advanced_options_content")) view.visibility = View.VISIBLE
            if (view.name() == "value_type_multi_state_button")
                view.findViewById<View>(R.id.buttonRight).visibility = View.GONE
            if (view is TextView && view !is EditText && view !is android.widget.Button &&
                view !is androidx.appcompat.view.menu.ActionMenuItemView && view.text.isNullOrEmpty() &&
                view.id != View.NO_ID && !view.name().startsWith("textinput_") && !view.name().startsWith("mtrl_")) {
                view.text = when {
                    view.name() == "title" -> "这是一项较长的配置名称与选项"
                    view.name() == "description" -> "选择配置内容及参数"
                    view.name() == "text_enabled" -> "已启用"
                    view.name() == "text_download_progress" -> "100%"
                    view.name().startsWith("label_") -> "设置"
                    view.name() in listOf("value_result", "value_threshold") -> "99%"
                    listOf("duration", "count", "confidence", "index", "priority").any { view.name().contains(it) } -> "12"
                    else -> "示例配置与参数"
                }
            }
            if (view is TextInputLayout) {
                view.isHintAnimationEnabled = false
                if (view.hint.isNullOrEmpty()) view.hint = "配置参数"
            }
            if (view is TextView && view.name() == "dialog_title") view.text = "配置与选项"
            if (view.name() in listOf("button_save", "button_delete")) view.visibility = View.VISIBLE
            if (view is EditText && view.text.isNullOrEmpty()) view.setText("500")
            if (view is TextView && view.name() in listOf("title", "description")) {
                view.visibility = View.VISIBLE
                if (view.text.isNullOrEmpty()) view.text = if (view.name() == "title") "这是一项较长的配置名称与选项" else "选择配置内容及参数"
            }
        }
    }

    @Test fun `swipe position precedes repetition and delay on separate rows`() {
        for (large in listOf(false, true)) {
            val root = LayoutInflater.from(context(large)).inflate(R.layout.dialog_config_action_swipe, null) as ViewGroup
            populate(root)
            root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val rows = listOf(R.id.field_repeat, R.id.field_repeat_delay, R.id.field_selection_swipe_position)
                .map { bounds(root, root.findViewById(it)) }
            assertTrue("Repeat overlaps the wait field: $rows", rows[0].bottom <= rows[1].top)
            assertTrue("Position must precede the repetition fields: $rows", rows[2].bottom <= rows[0].top)
        }
    }

    @Test fun `populated pages have no overlapping fields or vertically clipped text`() {
        val out = File("build/reports/ui-page-audit").apply { mkdirs() }
        out.listFiles()?.filter { it.extension == "png" }?.forEach { it.delete() }
        val issues = mutableListOf<String>()
        val controller = Robolectric.buildActivity(Activity::class.java)
        controller.get().setTheme(R.style.ScenarioConfigTheme)
        val activity = controller.setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        for (large in listOf(false, true)) for (name in MaterialUiLayoutTests().layouts) {
            val context = context(large)
            val id = context.resources.getIdentifier(name, "layout", context.packageName)
            val root = LayoutInflater.from(context).inflate(id, FrameLayout(context), false)
            populate(root)
            host.removeAllViews()
            host.addView(root)
            shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
            root.measure(View.MeasureSpec.makeMeasureSpec(if (root.layoutParams.width > 0) root.layoutParams.width else 320,
                if (root.layoutParams.width == ViewGroup.LayoutParams.WRAP_CONTENT) View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(if (root.layoutParams.height > 0) root.layoutParams.height else 640,
                    if (root.layoutParams.height == ViewGroup.LayoutParams.WRAP_CONTENT)
                        View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val fields = root.descendants().filter { view -> view.visibleIn(root) &&
                (view is TextInputLayout || view.name().startsWith("field_")) }
                .filter { view -> fieldsAncestor(root, view) == null }
            if (root is ViewGroup && (name.startsWith("dialog_config_") || name.startsWith("content_"))) {
                for (i in fields.indices) for (j in i + 1 until fields.size) {
                    val a = bounds(root, fields[i]); val b = bounds(root, fields[j])
                    if (Rect.intersects(a, b)) issues += "$name large=$large: ${fields[i].name()} $a overlaps ${fields[j].name()} $b"
                }
            }
            if (root is ViewGroup) {
                val texts = root.descendants().filterIsInstance<TextView>()
                    .filter { it.visibleIn(root) && it.text.isNotEmpty() && it !is EditText }
                for (i in texts.indices) for (j in i + 1 until texts.size) {
                    if (texts[i].parent !== texts[j].parent) continue
                    val a = bounds(root, texts[i]); val b = bounds(root, texts[j])
                    if (Rect.intersects(a, b)) issues += "$name large=$large: ${texts[i].name()} $a overlaps ${texts[j].name()} $b"
                }
            }
            for (text in root.descendants().filterIsInstance<TextView>().filter { it.visibleIn(root) && it.text.isNotEmpty() }) {
                val visibleLines = text.layout?.lineCount?.coerceAtMost(text.maxLines) ?: 0
                val textHeight = if (visibleLines > 0) text.layout.getLineBottom(visibleLines - 1) else 0
                if (textHeight > text.height - text.compoundPaddingTop - text.compoundPaddingBottom + 1)
                    issues += "$name large=$large: vertically clipped ${text.name()} textHeight=${text.layout.height} viewHeight=${text.height} lines=${text.layout.lineCount} max=${text.maxLines} padding=${text.compoundPaddingTop + text.compoundPaddingBottom} text=${text.text}"
            }
            val bitmap = Bitmap.createBitmap(root.width, root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(com.google.android.material.color.MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, 0))
            root.draw(canvas)
            File(out, "$name-${if (large) "large" else "normal"}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            // Also render full scroll content so controls below the fold are reviewed.
            for ((index, scroll) in root.descendants().filterIsInstance<androidx.core.widget.NestedScrollView>().withIndex()) {
                val child = scroll.getChildAt(0) ?: continue
                if (child.width <= 0 || child.height <= 0 || child.height <= scroll.height) continue
                val full = Bitmap.createBitmap(child.width, child.height, Bitmap.Config.ARGB_8888)
                val fullCanvas = Canvas(full)
                fullCanvas.drawColor(com.google.android.material.color.MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, 0))
                child.draw(fullCanvas)
                File(out, "$name-${if (large) "large" else "normal"}-scroll$index.png").outputStream().use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
                full.recycle()
            }
            root.cancelPendingInputEvents()
        }
        host.removeAllViews()
        controller.pause().stop().destroy()
        File(out, "geometry-candidates.txt").writeText(issues.joinToString("\n"))
        assertTrue("Populated UI geometry failures:\n${issues.joinToString("\n")}", issues.isEmpty())
    }

    @Test fun `offset preview drag edits coordinates while the surrounding form can scroll`() {
        val root = LayoutInflater.from(context(true)).inflate(R.layout.dialog_config_click_on_condition_offset, null) as ViewGroup
        populate(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val preview = root.findViewById<com.xm.zidonghua.core.ui.views.clickoffset.ClickOffsetView>(R.id.view_clickOffset)
        val scroll = root.descendants().filterIsInstance<androidx.core.widget.NestedScrollView>().single()
        val rect = bounds(root, preview)
        val x = rect.centerX().toFloat()
        val y = rect.top + 240f
        for ((index, action) in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP).withIndex()) {
            val event = android.view.MotionEvent.obtain(0, index * 16L, action, x, if (index == 0) y else y - 80f, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        assertEquals("Dragging the preview must not scroll the form", 0, scroll.scrollY)
        assertNotNull(preview.offsetValue)
        assertEquals(160f - preview.height / 2f, preview.offsetValue!!.y, 1f)
        scroll.fullScroll(View.FOCUS_DOWN)
        assertTrue("Coordinates below the preview must remain reachable", scroll.scrollY > 0)
    }

    @Test fun `search title and input modes remain exclusive with aligned actions`() {
        for (large in listOf(false, true)) {
            val root = LayoutInflater.from(context(large)).inflate(R.layout.include_dialog_search_top_bar, null) as ViewGroup
            val binding = com.xm.zidonghua.core.ui.databinding.IncludeDialogSearchTopBarBinding.bind(root)
            binding.setup(R.string.app_name, R.string.app_name)
            for (searching in listOf(false, true, false)) {
                if ((binding.searchEdit.visibility == View.VISIBLE) != searching) binding.buttonSearchCancel.performClick()
                root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                assertEquals(if (searching) View.GONE else View.VISIBLE, binding.dialogTitle.visibility)
                assertEquals(if (searching) View.VISIBLE else View.GONE, binding.searchEdit.visibility)
                val editor = if (searching) binding.searchEdit else binding.dialogTitle
                val text = bounds(root, editor)
                val action = bounds(root, binding.buttonSearchCancel)
                assertTrue("Header text under search/cancel button: $text / $action", text.right <= action.left)
                assertTrue("Search action lost touch target", action.width() >= 48 && action.height() >= 48)
            }
        }
    }

    @Test fun `timer validation and decimal guidance cannot overlap the restart setting`() {
        for (large in listOf(false, true)) {
            val root = LayoutInflater.from(context(large)).inflate(R.layout.dialog_config_condition_timer, null) as ViewGroup
            populate(root)
            val binding = com.xm.zidonghua.feature.smart.config.databinding.DialogConfigConditionTimerBinding.bind(root)
            binding.editDurationLayout.textLayout.helperText = root.context.getString(R.string.config_duration_hint)
            binding.editDurationLayout.textLayout.error = root.context.getString(R.string.config_duration_error)
            root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val duration = bounds(root, binding.editDurationLayout.root)
            val restart = bounds(root, binding.cardIsReset)
            assertTrue("Timer input overlaps restart setting: $duration / $restart", duration.bottom <= restart.top)
        }
    }

    @Test fun `numeric comparison choices remain readable on a small screen with large text`() {
        val root = LayoutInflater.from(context(true)).inflate(R.layout.dialog_config_condition_number, null) as ViewGroup
        populate(root)
        val binding = com.xm.zidonghua.feature.smart.config.databinding.DialogConfigConditionNumberBinding.bind(root)
        val values = binding.editValueLayout
        values.valueTypeMultiStateButton.setup(com.xm.zidonghua.core.ui.bindings.buttons.MultiStateButtonConfig(
            listOf(R.drawable.ic_numbers, R.drawable.ic_change_counter), true,
            labels = listOf(R.string.config_static_value, R.string.config_counter_value)))
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val operator = bounds(root, values.operatorField.root)
        val choices = bounds(root, values.valueTypeMultiStateButton.root)
        val input = bounds(root, values.counterOperandLayout)
        assertTrue("Comparison operator has insufficient width: $operator", operator.width() >= 200)
        assertTrue("Value type overlaps the operator", choices.top >= operator.bottom)
        assertTrue("Value input overlaps its type choices", input.top >= choices.bottom)
        assertTrue("Value choices extend outside the form", choices.right <= root.width)
    }

    private fun fieldsAncestor(root: View, view: View): View? {
        var parent = view.parent as? View
        while (parent != null && parent !== root) {
            if (parent is TextInputLayout || parent.name().startsWith("field_")) return parent
            parent = parent.parent as? View
        }
        return null
    }
}
