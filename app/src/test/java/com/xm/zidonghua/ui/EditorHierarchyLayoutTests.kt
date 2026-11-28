package com.xm.zidonghua.ui

import android.app.Application
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.bindings.dialogs.setActionLabel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,qualifiers="mdpi")
class EditorHierarchyLayoutTests {
    @Test fun `modal elevation does not recolor the fixed light canvas or form groups`() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),R.style.ScenarioConfigTheme)
        val surface=com.google.android.material.color.MaterialColors.getColor(context,com.google.android.material.R.attr.colorSurface,0)
        val overlay=com.google.android.material.elevation.ElevationOverlayProvider(context)
        for (elevation in listOf(0f,6f,28f,40f)) {
            assertEquals("Modal parent elevation must not tint explicit surface roles",surface,
                overlay.compositeOverlayIfNeeded(surface,elevation*context.resources.displayMetrics.density))
        }
    }

    @Test fun `all editor and chooser layouts retain consistent labeled headers in portrait and landscape`() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val layouts=listOf(
            R.layout.dialog_actions,
            R.layout.dialog_base_copy,
            R.layout.dialog_base_list,
            R.layout.dialog_base_multi_choice,
            R.layout.dialog_base_nav_bar,
            R.layout.dialog_config_action_change_counter,
            R.layout.dialog_config_action_click,
            R.layout.dialog_config_action_flow,
            R.layout.dialog_config_action_intent_actions,
            R.layout.dialog_config_action_intent_extra,
            R.layout.dialog_config_action_intent_flags,
            R.layout.dialog_config_action_notification,
            R.layout.dialog_config_action_pause,
            R.layout.dialog_config_action_scene,
            R.layout.dialog_config_action_set_text,
            R.layout.dialog_config_action_swipe,
            R.layout.dialog_config_action_system,
            R.layout.dialog_config_action_toggle_event,
            R.layout.dialog_config_click_on_condition_offset,
            R.layout.dialog_config_condition_broadcast,
            R.layout.dialog_config_condition_color,
            R.layout.dialog_config_condition_counter,
            R.layout.dialog_config_condition_image,
            R.layout.dialog_config_condition_number,
            R.layout.dialog_config_condition_text,
            R.layout.dialog_config_condition_timer,
            R.layout.dialog_config_events_toggle,
            R.layout.dialog_counter_creation,
            R.layout.dialog_event_config,
            R.layout.dialog_scenario_creation,
            R.layout.dialog_trigger_conditions
        )
        for ((width,height) in listOf(320 to 720,640 to 320)) {
            val config=Configuration(app.resources.configuration).apply {
                screenWidthDp=width;screenHeightDp=height;fontScale=1.3f
                orientation=if(width>height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            }
            val context=ContextThemeWrapper(app.createConfigurationContext(config),R.style.AppTheme)
            for(layout in layouts) {
                val root=LayoutInflater.from(context).inflate(layout,null) as ViewGroup
                val delete=root.findViewById<MaterialButton>(R.id.button_delete)
                val save=root.findViewById<MaterialButton>(R.id.button_save)
                for(button in listOfNotNull(delete,save,root.findViewById<MaterialButton>(R.id.button_copy))) {
                    if(button.id==R.id.button_save || button.id==R.id.button_copy &&
                        root.findViewById<View>(R.id.button_search_cancel)!=null)
                        assertTrue("Missing visible action name in "+context.resources.getResourceEntryName(layout),!button.text.isNullOrBlank())
                    else assertTrue("Secondary actions must use compact toolbar icons",button.text.isNullOrBlank())
                    assertNotNull(button.icon)
                    assertTrue(button.contentDescription.isNotBlank())
                }
                root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
                root.layout(0,0,width,height)
                val header=root.findViewById<View>(R.id.layout_top_bar)
                assertNotNull(header)
                assertTrue("Header clipped in "+context.resources.getResourceEntryName(layout),header.height>=48 && header.height<=height)
                assertNotNull(header.background)
                (root.findViewById<View>(R.id.nav_bar) as? com.google.android.material.navigationrail.NavigationRailView)?.let { rail ->
                    assertEquals("Landscape destinations must have visible names",
                        com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_LABELED,rail.labelVisibilityMode)
                }
            }
        }
    }

    @Test fun `changing save scope keeps the same icon and accessible completion label`() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),R.style.AppTheme)
        val binding=com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(context))
        binding.buttonSave.setActionLabel(R.string.config_finish)
        binding.buttonSave.contentDescription = context.getString(R.string.config_finish_draft)
        assertEquals(context.getString(R.string.config_finish),binding.buttonSave.text.toString())
        assertEquals(context.getString(R.string.config_finish_draft),binding.buttonSave.contentDescription)
        assertNotNull(binding.buttonSave.icon)
    }
}
