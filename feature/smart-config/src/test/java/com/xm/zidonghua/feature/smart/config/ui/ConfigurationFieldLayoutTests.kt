package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.xm.zidonghua.core.ui.bindings.dropdown.DropdownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.databinding.IncludeDropdownWithSelectorBinding
import com.xm.zidonghua.core.ui.databinding.IncludeInputFieldDropdownBinding
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeRuleExecutionBinding
import com.xm.zidonghua.feature.smart.config.ui.common.DurationFieldState
import com.xm.zidonghua.feature.smart.config.ui.common.durationField
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class ConfigurationFieldLayoutTests {
    private fun context(fontScale: Float = 1f): Context {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val configuration = Configuration(app.resources.configuration).apply { this.fontScale = fontScale }
        return ContextThemeWrapper(app.createConfigurationContext(configuration), com.xm.zidonghua.core.ui.R.style.AppTheme)
    }

    private fun descendants(view: View): List<View> = buildList {
        add(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) addAll(descendants(view.getChildAt(i)))
    }

    private fun measure(root: View, width: Int = 411) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    private fun verifyFields(context: Context, expectedHeight: Int?) {
        val inflater = LayoutInflater.from(context)
        val forms = listOf(
            IncludeRuleExecutionBinding.inflate(inflater).root,
            IncludeInputFieldDropdownBinding.inflate(inflater).root,
            IncludeDropdownWithSelectorBinding.inflate(inflater).root,
            inflater.inflate(R.layout.item_recording_touch_dropdown, null),
            durationField(context, R.string.ux_between_checks, DurationFieldState(500), 50L..60_000L, {}, {}),
        )
        val density = context.resources.displayMetrics.density
        for ((index, root) in forms.withIndex()) {
            val selectors = descendants(root).filterIsInstance<MaterialAutoCompleteTextView>()
            assertTrue("Missing selector in form $index", selectors.isNotEmpty())
            selectors.forEach { it.setText("执行一遍", false) }
            measure(root)
            for (field in descendants(root).filterIsInstance<TextInputEditText>().filter { it.height > 0 }) {
                if (expectedHeight != null) assertEquals("Paired input and selector must align in form $index", expectedHeight * density, field.height.toFloat(), 1f)
            }
            for (view in selectors) {
                if (expectedHeight != null) assertEquals("Form $index has an oversized selector", expectedHeight * density, view.height.toFloat(), 1f)
                assertTrue("Selector lost its minimum touch area", view.height >= 48 * density)
                val textHeight = view.layout.getLineBottom(0) - view.layout.getLineTop(0)
                assertTrue("Selected text is clipped", view.height - view.paddingTop - view.paddingBottom >= textHeight)
                assertEquals("Selected text must stay on one line", 1, view.lineCount)
                assertEquals("执行一遍", view.text.toString())
            }
        }
    }

    @Test fun `all XML and programmatic selectors have the same 56dp portrait height`() = verifyFields(context(), 56)

    @Test
    @Config(qualifiers = "zh-rCN-w891dp-h411dp-land-mdpi")
    fun `landscape selectors stay compact without shrinking the touch area`() = verifyFields(context(), 48)

    @Test fun `large text grows the field instead of clipping the label`() = verifyFields(context(1.6f), null)

    @Test fun `menu rows retain 48dp targets and click selection`() {
        val context = context()
        val field = IncludeInputFieldDropdownBinding.inflate(LayoutInflater.from(context))
        var selected: DropdownItem? = null
        val choices = listOf(DropdownItem(R.string.ux_once), DropdownItem(R.string.ux_count))
        field.setItems(choices, { selected = it })
        val item = field.textField.adapter.getView(1, null, FrameLayout(context))
        measure(item)
        assertEquals(48, item.height)
        item.performClick()
        assertSame(choices[1], selected)
        assertEquals(context.getString(R.string.ux_count), field.textField.text.toString())
    }

    @Test fun `editable sections are distinct from the page and retain consistent borders`() {
        val context = context()
        val inflater = LayoutInflater.from(context)
        val surface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, 0)
        val cardSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerLowest, 0)
        for (layout in listOf(R.layout.dialog_event_config, R.layout.dialog_config_action_click,
            R.layout.dialog_config_condition_image, R.layout.dialog_config_action_notification, R.layout.dialog_config_condition_timer)) {
            val cards = descendants(inflater.inflate(layout, null)).filterIsInstance<MaterialCardView>()
            assertTrue("Missing section grouping", cards.isNotEmpty())
            assertTrue("Editable cards are missing their shared surface", cards.any { it.cardBackgroundColor.defaultColor == cardSurface })
            for (card in cards.filter { it.cardBackgroundColor.defaultColor == cardSurface }) {
                assertNotEquals("Card cannot disappear into the page", surface, card.cardBackgroundColor.defaultColor)
                assertTrue("Section boundary is missing", card.strokeWidth >= 1)
            }
        }
    }
}
