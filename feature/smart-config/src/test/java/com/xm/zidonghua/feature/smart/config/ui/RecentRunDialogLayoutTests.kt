package com.xm.zidonghua.feature.smart.config.ui

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.domain.RecentRun
import com.xm.zidonghua.core.processing.domain.RunEntry
import com.xm.zidonghua.feature.smart.config.ui.common.showRecentRunResult
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogRecentRunBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.Shadows.shadowOf
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class RecentRunDialogLayoutTests {
    private fun id(value: Long) = Identifier(databaseId = value)
    private val actions = (3L..72L).map { Pause(id(it), id(2), "较长的动作名称 $it", (it - 3).toInt(), 500) }
    private val rule = RuleEvent(id(2), id(1), "较长的规则名称", AND, actions)
    private val run = RecentRun(1, 100, 200, DiagnosticReason.ALL_RULES_COMPLETE, 1,
        actions.map { RunEntry(2, it.getValidId(), DiagnosticReason.NONE, true) })

    private fun context(activity: Activity, fontScale: Float = 1f): ContextThemeWrapper {
        val config = Configuration(activity.resources.configuration).apply {
            this.fontScale = fontScale
            setLocale(Locale.SIMPLIFIED_CHINESE)
        }
        return ContextThemeWrapper(activity.createConfigurationContext(config), com.xm.zidonghua.core.ui.R.style.AppTheme)
    }

    private fun measure(dialog: AlertDialog, width: Int, height: Int): ViewGroup {
        val root = dialog.findViewById<ViewGroup>(androidx.appcompat.R.id.parentPanel)!!
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        return root
    }

    private fun bounds(root: ViewGroup, view: View) = Rect(view.scrollX, view.scrollY,
        view.scrollX + view.width, view.scrollY + view.height).also {
        root.offsetDescendantRectToMyCoords(view, it)
    }

    @Test fun `both footer buttons fit compact windows with large text and long results`() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            for (fontScale in listOf(1f, 1.5f, 2f)) {
                val context = context(activity, fontScale)
                for ((width, height) in listOf(320 to 240, 320 to 320, 360 to 640, 640 to 280)) {
                    context.showRecentRunResult(run, listOf(rule), onClear = {}, onEdit = { _, _ -> })
                    val dialog = ShadowDialog.getLatestDialog() as AlertDialog
                    try {
                        val root = measure(dialog, width, height)
                        val title = dialog.findViewById<TextView>(R.id.recent_run_title)!!
                        assertEquals(24f * context.resources.displayMetrics.scaledDensity, title.textSize, .01f)
                        for (which in listOf(R.id.recent_run_close, R.id.recent_run_clear)) {
                            val button = dialog.findViewById<View>(which)!!
                            val bounds = bounds(root, button)
                            assertTrue("$width x $height font=$fontScale button=$which bounds=$bounds root=${root.height}",
                                button.height > 0 && bounds.top >= 0 && bounds.bottom <= root.height)
                            var parent = button.parent as ViewGroup
                            while (parent !== root) {
                                val visible = Rect(0, 0, parent.width, parent.height)
                                root.offsetDescendantRectToMyCoords(parent, visible)
                                assertTrue("Button clipped by ${parent.javaClass.simpleName}: $bounds / $visible, $width x $height font=$fontScale",
                                    visible.contains(bounds))
                                parent = parent.parent as ViewGroup
                            }
                        }
                    } finally { dialog.dismiss() }
                }
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun `last record remains reachable while footer stays fixed and editing keeps the correct target`() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            var edited: Pair<Long, Long?>? = null
            context(controller.get(), 1.5f).showRecentRunResult(run, listOf(rule), onClear = {}, onEdit = { rule, action -> edited = rule to action })
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val binding = DialogRecentRunBinding.bind(dialog.findViewById(R.id.recent_run_content)!!)
            val root = measure(dialog, 320, 320)
            val footer = bounds(root, binding.recentRunActions)
            binding.recentRunScroll.scrollTo(0, binding.recentRunEntries.height - binding.recentRunScroll.height)
            assertTrue(binding.recentRunScroll.scrollY > 0)
            val last = binding.recentRunEntries.getChildAt(binding.recentRunEntries.childCount - 1)
            val visible = bounds(root, binding.recentRunScroll)
            val item = bounds(root, last)
            assertTrue("Last record is unreachable: $item / $visible", item.bottom <= visible.bottom && item.bottom > visible.top)
            assertEquals(footer, bounds(root, binding.recentRunActions))
            assertTrue(last.performClick())
            assertEquals(2L to 72L, edited)
            assertFalse(dialog.isShowing)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun `close preserves the record and clear invokes its callback once then dismisses`() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val context = context(controller.get())
            var clears = 0
            context.showRecentRunResult(run, listOf(rule), onClear = { clears++ }, onEdit = { _, _ -> })
            var dialog = ShadowDialog.getLatestDialog() as AlertDialog
            dialog.findViewById<View>(R.id.recent_run_close)!!.performClick()
            assertFalse(dialog.isShowing); assertEquals(0, clears)
            context.showRecentRunResult(run, listOf(rule), onClear = { clears++ }, onEdit = { _, _ -> })
            dialog = ShadowDialog.getLatestDialog() as AlertDialog
            dialog.findViewById<View>(R.id.recent_run_clear)!!.performClick()
            assertFalse(dialog.isShowing); assertEquals(1, clears)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun `overlay entry uses the same content and empty results can still be dismissed`() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val context = context(controller.get())
            context.showRecentRunResult(run, listOf(rule), overlay = true, onClear = {}, onEdit = { _, _ -> })
            var dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, dialog.window!!.attributes.type)
            assertNotNull(dialog.findViewById<View>(R.id.recent_run_content))
            dialog.findViewById<View>(R.id.recent_run_close)!!.performClick()
            context.showRecentRunResult(null, emptyList(), onClear = { fail("No record to clear") }, onEdit = { _, _ -> fail("No record to edit") })
            dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(context.getString(R.string.productivity_run_empty), dialog.findViewById<TextView>(android.R.id.message)!!.text)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(dialog.isShowing)
        } finally { controller.pause().stop().destroy() }
    }
}
