package com.xm.zidonghua.ui

import android.app.Application
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.xm.zidonghua.core.ui.databinding.OverlayStepDebugPanelBinding
import com.xm.zidonghua.core.ui.bindings.fitToViewport
import com.xm.zidonghua.core.ui.bindings.stepDebugMenuWidth
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.util.Locale

/** Actual merged layouts and theme attributes, including dependency layouts and custom views. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = MaterialUiTestApplication::class, qualifiers = "w320dp-h640dp-mdpi")
class MaterialUiLayoutTests {
    @Test fun `rule debug controls fit a small phone and use readable semantic colors`() {
        for (large in listOf(false, true)) {
            val context = context(false, large)
            val root = LayoutInflater.from(context).inflate(R.layout.overlay_rule_debug, null) as ViewGroup
            root.findViewById<TextView>(R.id.text_mode).text = "逐步确认"
            root.findViewById<TextView>(R.id.text_step_name).text = "第 1/12 步 • 点击"
            root.findViewById<TextView>(R.id.text_status).text = "已暂停 · 动作 1 / 12"
            root.findViewById<TextView>(R.id.text_step_detail).text = "点击\n本动作第 1 / ∞ 次"
            root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            assertTrue("Paused debug panel has excessive empty height", root.measuredHeight < 400)
            val background = com.google.android.material.color.MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorSurfaceContainerHigh, 0)
            for (id in listOf(R.id.btn_step_action, R.id.btn_step_edit, R.id.btn_step_insert_before, R.id.btn_step_insert_after)) {
                val view = root.findViewById<TextView>(id)
                val bounds = android.graphics.Rect(0, 0, view.width, view.height)
                root.offsetDescendantRectToMyCoords(view, bounds)
                assertTrue("Debug button outside phone: $bounds", bounds.left >= 0 && bounds.right <= 320)
                assertTrue("Debug button lost touch target", view.width >= 48 && view.height >= 48)
            }
            for (id in listOf(R.id.text_step_name, R.id.text_status, R.id.text_step_detail)) {
                val view = root.findViewById<TextView>(id)
                assertTrue("Low contrast in debug panel", androidx.core.graphics.ColorUtils.calculateContrast(
                    view.currentTextColor, background) >= 4.5)
            }
            assertEquals(root.findViewById<View>(R.id.btn_step_insert_before).top, root.findViewById<View>(R.id.btn_step_insert_after).top)
            assertEquals(root.findViewById<View>(R.id.btn_step_edit).top, root.findViewById<View>(R.id.btn_step_action).top)
        }
    }

    @Test fun `debug toolbar sizing ignores hidden controls`() {
        val root = LayoutInflater.from(context(false, false)).inflate(R.layout.overlay_rule_debug, null)
        val toolbar = root.findViewById<ViewGroup>(R.id.menu_items)
        for (i in 0 until toolbar.childCount) toolbar.getChildAt(i).visibility = View.GONE
        root.findViewById<View>(R.id.btn_stop).visibility = View.VISIBLE
        root.findViewById<View>(R.id.btn_move).visibility = View.VISIBLE
        val padding = toolbar.paddingLeft + toolbar.paddingRight
        assertEquals(48 + padding, toolbar.stepDebugMenuWidth(false))
        assertEquals(96 + padding, toolbar.stepDebugMenuWidth(true))
    }

    @Test fun `shared debug panel scrolls long errors inside the safe viewport`() {
        val root = LayoutInflater.from(context(false, true)).inflate(R.layout.overlay_step_debug_panel, null)
        val panel = OverlayStepDebugPanelBinding.bind(root)
        panel.textStepError.text = "执行失败，需要检查当前步骤。".repeat(30)
        panel.textStepError.visibility = View.VISIBLE
        panel.fitToViewport(640, 240, 112)
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertTrue(root.measuredHeight <= 240)
        assertTrue("Long error must scroll instead of pushing controls off screen",
            panel.root.getChildAt(0).height > panel.root.height)
    }

    @Test fun `ordinary menu exposes step debugging and the rule editor has no duplicate entry`() {
        val inflater = LayoutInflater.from(context(false, false))
        val menu = inflater.inflate(R.layout.overlay_menu, null)
        val button = menu.findViewById<View>(R.id.btn_rule_debug)
        assertNotNull(button)
        assertEquals("按步调试", button.contentDescription.toString())
        val editor = inflater.inflate(R.layout.dialog_event_config, null)
        assertEquals(0, editor.resources.getIdentifier("card_rule_debug", "id", context(false, false).packageName))
    }
    @Test fun `system night mode keeps the same fixed light palette`() {
        val roles = listOf(
            androidx.appcompat.R.attr.colorPrimary,
            com.google.android.material.R.attr.colorSurface,
            com.google.android.material.R.attr.colorSurfaceContainerHigh,
            com.google.android.material.R.attr.colorOnSurface,
        )
        val day = context(false, false)
        val night = context(true, false)
        for (role in roles) assertEquals(
            com.google.android.material.color.MaterialColors.getColor(day, role, 0),
            com.google.android.material.color.MaterialColors.getColor(night, role, 0),
        )
        val surface = com.google.android.material.color.MaterialColors.getColor(night, com.google.android.material.R.attr.colorSurface, 0)
        assertTrue(androidx.core.graphics.ColorUtils.calculateLuminance(surface) > .8)
    }

    @Test fun `unified debug text has contrast against the actual panel drawable`() {
        for (night in listOf(false, true)) {
            val context = context(night, false)
            val root = LayoutInflater.from(context).inflate(R.layout.overlay_rule_debug, null)
            val panel = root.findViewById<View>(R.id.layout_step_preview)
            val drawable = panel.background as android.graphics.drawable.GradientDrawable
            val background = drawable.color!!.defaultColor
            assertEquals("Panel must not mix with arbitrary content underneath", 255, android.graphics.Color.alpha(background))
            for (id in listOf(R.id.text_mode, R.id.text_status, R.id.text_step_name, R.id.text_step_detail, R.id.btn_step_insert_before, R.id.btn_step_insert_after, R.id.btn_step_edit)) {
                val text = root.findViewById<TextView>(id)
                val contrast = androidx.core.graphics.ColorUtils.calculateContrast(text.currentTextColor, background)
                assertTrue("Unreadable debug panel text: id=$id, night=$night, contrast=$contrast", contrast >= 4.5)
            }
        }
    }

    @Test fun `unified debug controls fit a 320dp phone with large text`() {
        val context = context(false, true)
        val root = LayoutInflater.from(context).inflate(R.layout.overlay_rule_debug, null) as ViewGroup
        root.findViewById<View>(R.id.layout_step_preview).visibility = View.VISIBLE
        root.findViewById<View>(R.id.layout_step_insertion).visibility = View.VISIBLE
        root.findViewById<View>(R.id.layout_step_controls).visibility = View.VISIBLE
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        for (id in listOf(R.id.btn_step_insert_before, R.id.btn_step_insert_after, R.id.btn_step_edit, R.id.btn_step_action)) {
            val view = root.findViewById<View>(id)
            val bounds = android.graphics.Rect(0, 0, view.width, view.height)
            root.offsetDescendantRectToMyCoords(view, bounds)
            assertTrue("Debug control exceeds phone width: $bounds", bounds.left >= 0 && bounds.right <= 320)
            assertTrue("Debug control lost its touch target", view.width >= 48 && view.height >= 48)
        }
    }

    @Test fun `choice rows center title and description with the icon`() {
        for (hasDescription in listOf(false, true)) {
            val context = context(false, true)
            val root = LayoutInflater.from(context).inflate(com.xm.zidonghua.core.common.overlays.R.layout.item_multi_choice, null) as ViewGroup
            val title = root.findViewById<TextView>(com.xm.zidonghua.core.common.overlays.R.id.choice_title)
            val description = root.findViewById<TextView>(com.xm.zidonghua.core.common.overlays.R.id.choice_description)
            val icon = root.findViewById<View>(com.xm.zidonghua.core.common.overlays.R.id.choice_icon)
            title.text = "条件与循环"
            description.text = "根据图片判断分支，或者重复执行步骤。"
            description.visibility = if (hasDescription) View.VISIBLE else View.GONE
            root.measure(View.MeasureSpec.makeMeasureSpec(288, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val bottom = if (hasDescription) description.bottom else title.bottom
            assertTrue("Choice text is not centered with its icon", kotlin.math.abs((title.top + bottom) - (icon.top + icon.bottom)) <= 2)
            if (hasDescription) assertTrue(title.bottom <= description.top)
        }
    }

    private fun context(night: Boolean, large: Boolean): ContextThemeWrapper {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val config = Configuration(app.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            fontScale = if (large) 1.3f else 1f
            setLocale(Locale.SIMPLIFIED_CHINESE)
        }
        return ContextThemeWrapper(app.createConfigurationContext(config), R.style.ScenarioConfigTheme)
    }

    @Test fun `all UI layouts inflate with day night narrow phone and large font themes`() {
        val errors = mutableListOf<String>()
        for (night in listOf(false, true)) for (large in listOf(false, true)) {
            val context = context(night, large)
            val pkg = context.resources.getResourcePackageName(R.layout.fragment_scenarios)
            for ((index, name) in layouts.withIndex()) {
                System.err.println("UI render: $name (night=$night, large=$large)")
                try {
                    val id = context.resources.getIdentifier(name, "layout", pkg)
                    assertTrue("Missing layout $name", id != 0)
                    val root = LayoutInflater.from(context).inflate(id, FrameLayout(context), false)
                    root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST))
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    root.cancelPendingInputEvents()
                    shadowOf(Looper.getMainLooper()).idle()
                    if (index % 10 == 0) System.gc()
                } catch (error: Exception) {
                    var cause: Throwable = error
                    while (cause.cause != null) cause = cause.cause!!
                    errors += "$name (night=$night, large=$large): ${cause.javaClass.simpleName}: ${cause.message}"
                }
            }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test fun `long Chinese setting rows keep their switch and selector outside the text`() {
        for (night in listOf(false, true)) for (name in listOf("include_field_switch", "include_field_selector")) {
            val context = context(night, true)
            val pkg = context.resources.getResourcePackageName(R.layout.fragment_scenarios)
            val root = LayoutInflater.from(context).inflate(context.resources.getIdentifier(name,"layout",pkg), null) as ViewGroup
            val title = root.findViewById<TextView>(com.xm.zidonghua.core.ui.R.id.title)
            val description = root.findViewById<TextView>(com.xm.zidonghua.core.ui.R.id.description)
            title.visibility = View.VISIBLE; description.visibility = View.VISIBLE
            title.text = "录制过程中保持屏幕常亮并显示运行状态"
            description.text = "开启后按照现有配置运行，长说明文字应完整换行，不能遮挡右侧控件。"
            root.measure(View.MeasureSpec.makeMeasureSpec(288, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    root.cancelPendingInputEvents()
                    shadowOf(Looper.getMainLooper()).idle()
            val text = root.findViewById<View>(com.xm.zidonghua.core.ui.R.id.title_and_description)
            val trailing = root.findViewById<View>(if(name.endsWith("switch")) com.xm.zidonghua.core.ui.R.id.toggle_switch else com.xm.zidonghua.core.ui.R.id.chevron)
            assertTrue("$name text overlaps control", text.right <= trailing.left)
            assertTrue("$name touch row too small",root.measuredHeight >= 48)
            assertTrue("$name text lost width",title.measuredWidth > 100)
            assertTrue("$name description not wrapping: lines=${description.lineCount}, width=${description.width}, height=${description.height}, row=${root.height}",description.lineCount > 1)
        }
    }

    @Test fun `toolbar actions retain clear affordances and 48dp targets with large font`() {
        val context = context(false, true)
        val root = LayoutInflater.from(context).inflate(com.xm.zidonghua.core.ui.R.layout.include_dialog_navigation_top_bar, null) as ViewGroup
        val save = root.findViewById<View>(com.xm.zidonghua.core.ui.R.id.button_save).apply { visibility = View.VISIBLE }
        val close = root.findViewById<View>(com.xm.zidonghua.core.ui.R.id.button_dismiss)
        val copy = root.findViewById<View>(com.xm.zidonghua.core.ui.R.id.button_copy).apply { visibility = View.VISIBLE }
        val clear = root.findViewById<View>(com.xm.zidonghua.core.ui.R.id.button_delete).apply { visibility = View.VISIBLE }
        root.findViewById<TextView>(com.xm.zidonghua.core.ui.R.id.dialog_title).text = "这是一个很长的场景编辑标题"
        root.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(240,View.MeasureSpec.AT_MOST))
        root.layout(0,0,320,root.measuredHeight)
        assertEquals(close.top,save.top);assertEquals(close.bottom,save.bottom)
        assertTrue(close.width>=48 && close.height>=48 && save.width>=48 && save.height>=48)
        fun rect(v:View)=android.graphics.Rect(0,0,v.width,v.height).also {root.offsetDescendantRectToMyCoords(v,it)}
        assertFalse(android.graphics.Rect.intersects(rect(copy),rect(clear)))
        assertEquals(rect(save).centerY(),rect(copy).centerY())
        assertEquals(rect(save).centerY(),rect(clear).centerY())
        for(button in listOf(copy,clear,save)) {
            if(button==save) assertFalse((button as TextView).text.isNullOrBlank())
            else assertTrue((button as TextView).text.isNullOrBlank())
            assertFalse(button.contentDescription.isNullOrBlank())
            assertTrue(rect(button).right<=root.width && rect(button).bottom<=root.height)
        }
        val title = root.findViewById<TextView>(com.xm.zidonghua.core.ui.R.id.dialog_title)
        assertTrue(title.left>=close.right && title.right<=rect(clear).left && title.width>0)
    }

    @Test fun `unlimited control text stays readable in both checked states`() {
        for (large in listOf(false, true)) {
            val themed = context(false, large)
            val root = LayoutInflater.from(themed).inflate(R.layout.include_field_text_input_with_checkbox, null)
            val button = root.findViewById<com.google.android.material.button.MaterialButton>(R.id.button_checkbox)
            button.text = "不限"
            button.icon = null
            root.measure(View.MeasureSpec.makeMeasureSpec(288, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            for (checked in listOf(false, true)) {
                button.isChecked = checked
                val fill = button.backgroundTintList!!.getColorForState(button.drawableState, 0)
                val surface = com.google.android.material.color.MaterialColors.getColor(themed,
                    com.google.android.material.R.attr.colorSurfaceContainerLowest, 0)
                val background = androidx.core.graphics.ColorUtils.compositeColors(fill, surface)
                assertTrue("Unreadable unlimited control: checked=$checked, large=$large",
                    androidx.core.graphics.ColorUtils.calculateContrast(button.currentTextColor, background) >= 4.5)
            }
            assertTrue(button.width >= 48 && button.height >= 48)
            assertTrue("Unlimited label is clipped", button.paint.measureText(button.text.toString()) <=
                button.width - button.compoundPaddingLeft - button.compoundPaddingRight)
        }
    }

    @Test fun `light and dark semantic text colors meet normal text contrast`() {
        val pairs = listOf(
            com.google.android.material.R.attr.colorOnPrimary to androidx.appcompat.R.attr.colorPrimary,
            com.google.android.material.R.attr.colorOnPrimaryContainer to com.google.android.material.R.attr.colorPrimaryContainer,
            com.google.android.material.R.attr.colorOnSecondaryContainer to com.google.android.material.R.attr.colorSecondaryContainer,
            com.google.android.material.R.attr.colorOnSurface to com.google.android.material.R.attr.colorSurface,
            com.google.android.material.R.attr.colorOnSurfaceVariant to com.google.android.material.R.attr.colorSurfaceContainerLow,
            com.google.android.material.R.attr.colorOnError to androidx.appcompat.R.attr.colorError,
        )
        for (night in listOf(false, true)) {
            val context = context(night, false)
            for ((foreground, background) in pairs) {
                val fg = com.google.android.material.color.MaterialColors.getColor(context, foreground, 0)
                val bg = com.google.android.material.color.MaterialColors.getColor(context, background, 0)
                val contrast = androidx.core.graphics.ColorUtils.calculateContrast(fg, bg)
                assertTrue("Insufficient semantic text contrast: $contrast, night=$night", contrast >= 4.5)
            }
        }
    }

    @Test fun `scene more action keeps a full touch target with bundled Chinese fonts`() {
        val context = context(false, true)
        val root = LayoutInflater.from(context).inflate(R.layout.item_empty_scenario, FrameLayout(context), false)
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, 320, root.measuredHeight)
        val button = root.findViewById<View>(R.id.button_more)
        assertTrue(button.width >= 48)
        assertTrue(button.height >= 48)
        assertTrue(button.contentDescription.isNotBlank())
    }

    internal val layouts = listOf(
        "dialog_stop_with_volume_down",
        "dialog_help_slideshow",
        "item_help_slideshow_page",
        "activity_qstile_launcher",
        "activity_recording_self_test",
        "activity_transparent",
        "content_intent_config_advanced",
        "content_intent_config_simple",
        "content_scenario_config",
        "content_rule_list",
        "dialog_backup",
        "dialog_base_copy",
        "dialog_base_list",
        "dialog_base_multi_choice",
        "dialog_base_nav_bar",
        "dialog_config_action_change_counter",
        "dialog_config_action_click",
        "dialog_config_action_intent_actions",
        "dialog_config_action_intent_extra",
        "dialog_config_action_intent_flags",
        "dialog_config_action_scene",
        "dialog_config_action_flow",
        "overlay_touch_recorder_menu",
        "dialog_config_action_notification",
        "dialog_config_action_pause",
        "dialog_config_action_set_text",
        "dialog_config_action_swipe",
        "dialog_config_action_system",
        "dialog_config_action_toggle_event",
        "dialog_config_click_on_condition_offset",
        "dialog_config_condition_broadcast",
        "dialog_config_condition_color",
        "dialog_config_condition_counter",
        "dialog_config_condition_image",
        "dialog_config_condition_number",
        "dialog_config_condition_text",
        "dialog_config_condition_timer",
        "dialog_config_events_toggle",
        "dialog_counter_creation",
        "dialog_event_config",
        "dialog_group_name",
        "dialog_manage_groups",
        "dialog_permission",
        "dialog_scenario_copy",
        "dialog_scenario_creation",
        "dialog_actions",
        "fragment_scenarios",
        "fragment_settings",
        "include_button_multi_state",
        "include_button_text_dual_state",
        "include_card_zoomed_view",
        "include_children_container",
        "include_counter_selection",
        "include_dialog_navigation_top_bar",
        "include_dialog_search_top_bar",
        "include_dropdown_with_selector",
        "include_field_child_selector",
        "include_field_data_display",
        "include_field_dual_state_text",
        "include_field_event_children",
        "include_field_multi_state",
        "include_field_selector",
        "include_field_slider",
        "include_field_switch",
        "include_field_text_input",
        "include_field_text_input_with_checkbox",
        "include_floating_action_buttons",
        "include_input_field_dropdown",
        "include_loadable_button",
        "include_loadable_button_outlined",
        "include_loadable_list",
        "include_rgb_slider",
        "include_screen_condition_card",
        "include_static_or_counter_selection",
        "include_title_and_description",
        "item_alphabet",
        "item_application",
        "item_component_name",
        "item_copy_action",
        "item_counter_config",
        "item_counter_name",
        "item_counter_reference",
        "item_dropdown",
        "item_empty_scenario",
        "item_event_child_description",
        "item_event_toggle",
        "item_fix_copy_child",
        "item_fix_copy_missing_ref",
        "item_group_option",
        "item_intent_action",
        "item_intent_extra_card",
        "item_intent_flag",
        "item_list_header",
        "item_recording_touch_dropdown",
        "item_message_header",
        "item_multi_choice",
        "item_multi_choice_small",
        "item_new_copy_card",
        "item_rule_condition",
        "item_scenario_group_header",
        "item_screen_condition_grid",
        "item_screen_condition_list",
        "item_screen_event",
        "item_action",
        "item_smart_scenario",
        "item_trigger_condition",
        "overlay_color_capture_menu",
        "overlay_color_capture_zoom_view_land",
        "overlay_color_capture_zoom_view_port",
        "overlay_recorder_menu",
        "overlay_recorder_surface",
        "overlay_menu",
        "overlay_menu_back_to_previous",
        "overlay_position_selection_menu",
        "overlay_position_selection_view",
        "overlay_rule_debug",
        "overlay_step_debug_panel",
        "overlay_try_image_condition_menu",
        "overlay_validation_menu",
        "view_bottom_nav_bar"
    )
}

/** Supply display metrics to real recording views; no service or recorder is started. */
class MaterialUiTestApplication : Application(), dagger.hilt.internal.GeneratedComponentManager<Any> {
    private val metrics by lazy { com.xm.zidonghua.core.display.config.DisplayConfigManager(this) }
    private val component = object : com.xm.zidonghua.core.display.di.DisplayEntryPoint,
        dagger.hilt.internal.GeneratedComponent {
        override fun displayMetrics() = metrics
        override fun displayRecorder(): com.xm.zidonghua.core.display.recorder.DisplayRecorder =
            error("Layout rendering must not request a screen recorder")
    }
    override fun generatedComponent(): Any = component
}
