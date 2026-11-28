package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Point
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.ChangeCounter
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.ComparisonOperation
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.ui.bindings.fields.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.*
import com.xm.zidonghua.feature.smart.config.ui.common.*
import com.xm.zidonghua.feature.smart.config.ui.event.configurationPreview
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.counter.setValueInfo
import com.xm.zidonghua.feature.smart.config.ui.common.model.counter.UiStaticOrCounterSelection
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN-mdpi")
class ConfigurationAuditTests {
    private fun context(scale: Float = 1f, landscape: Boolean = false): ContextThemeWrapper {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val config = Configuration(app.resources.configuration).apply {
            fontScale = scale
            orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            screenWidthDp = if (landscape) 800 else 360
            screenHeightDp = if (landscape) 360 else 800
        }
        return ContextThemeWrapper(app.createConfigurationContext(config), com.xm.zidonghua.core.ui.R.style.AppTheme)
    }

    @Test fun `negative operands use a signed keyboard and remain valid in all three consumer forms`() {
        val ctx = context()
        val inflater = LayoutInflater.from(ctx)
        val forms = listOf(DialogConfigConditionNumberBinding.inflate(inflater).editValueLayout,
            DialogConfigConditionCounterBinding.inflate(inflater).editValueLayout,
            DialogConfigActionChangeCounterBinding.inflate(inflater).editValueLayout)
        for (form in forms) for (number in listOf(-12.5, 0.0, 42.25)) {
            form.setValueInfo(UiStaticOrCounterSelection.StaticValue(number))
            assertEquals(number, form.staticValueLayout.textField.text.toString().toDouble(), 0.0)
            assertNull(form.staticValueLayout.textLayout.error)
            assertTrue(form.staticValueLayout.textField.inputType and InputType.TYPE_NUMBER_FLAG_SIGNED != 0)
        }
        for (form in forms) {
            form.setValueInfo(UiStaticOrCounterSelection.StaticValue(Double.NaN))
            assertNotNull(form.staticValueLayout.textLayout.error)
        }
        val id = Identifier(databaseId = 1)
        val operand = CounterOperationValue.Number(-12.5)
        val numeric = ScreenCondition.Number(id, id, "Number", 80, true, 0,
            android.graphics.Rect(0, 0, 40, 40), ComparisonOperation.EQUALS, operand)
        val counter = TriggerCondition.OnCounterCountReached(id, id, "Counter", "n", ComparisonOperation.EQUALS, operand)
        val change = ChangeCounter(id, id, "Set", 0, "n", ChangeCounter.OperationType.SET, operand)
        assertTrue(numeric.isComplete()); assertTrue(counter.isComplete()); assertTrue(change.isComplete())
        assertEquals(operand, (change.deepCopy() as ChangeCounter).operationValue)
    }

    @Test fun `number parsing settings are grouped with recognition before the comparison controls`() {
        val b = DialogConfigConditionNumberBinding.inflate(LayoutInflater.from(context()))
        assertSame(b.fieldSelectArea.root.parent, b.fieldNumberFormat.root.parent)
        assertNotSame(b.fieldNumberFormat.root.parent, b.editValueLayout.root.parent)
    }

    @Test fun `condition and action previews stay short without concealing incomplete items`() {
        val items = (1..7).map { com.xm.zidonghua.feature.smart.config.ui.event.EventChildrenItem(
            R.drawable.ic_wait, false, "Item $it", "") }
        assertEquals(items.take(3), items.configurationPreview())
        val incomplete = items.mapIndexed { index, item -> item.copy(isInError = index == 6) }
        assertEquals(incomplete, incomplete.configurationPreview())
    }

    @Test fun `folded options expose one summary and expanded options expose fields without a duplicate summary`() {
        val b = IncludeConfigurationOptionsBinding.inflate(LayoutInflater.from(context()))
        val state = AdvancedOptionsState()
        val options = AdvancedOptions(b.buttonMoreOptions, b.optionsSummary, b.advancedContent, state)
        options.render("3 次 · 500 毫秒")
        assertEquals(View.VISIBLE, b.optionsSummary.visibility)
        assertEquals(View.GONE, b.advancedContent.visibility)
        b.buttonMoreOptions.performClick()
        assertEquals(View.GONE, b.optionsSummary.visibility)
        assertEquals(View.VISIBLE, b.advancedContent.visibility)
        options.render("4 次 · 1 秒")
        b.buttonMoreOptions.performClick()
        assertEquals(View.VISIBLE, b.optionsSummary.visibility)
        assertEquals("4 次 · 1 秒", b.optionsSummary.text.toString())
        options.render("参数未完成", invalid = true)
        assertEquals(View.GONE, b.optionsSummary.visibility)
        assertEquals(View.VISIBLE, b.advancedContent.visibility)
    }

    @Test fun `shared touch repetition retains the finite count when unlimited is enabled and disabled`() {
        val b = com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputWithCheckboxBinding.inflate(LayoutInflater.from(context()))
        var count = 3; var unlimited = false
        b.setupExecutionCount(R.string.ux_single_action_repeat, { count = it }, { unlimited = !unlimited; b.updateExecutionCount(count, unlimited) })
        b.updateExecutionCount(count, unlimited)
        b.buttonCheckbox.performClick()
        assertTrue(unlimited); assertFalse(b.editTextFieldLayout.isEnabled)
        b.buttonCheckbox.performClick()
        assertFalse(unlimited); assertTrue(b.editTextFieldLayout.isEnabled)
        assertEquals("3", b.textField.text.toString())
        b.textField.requestFocus(); b.textField.setText("0")
        b.updateExecutionCount(count, unlimited)
        assertNotNull(b.editTextFieldLayout.error)
    }

    @Test fun `shared options and short delay labels remain usable in portrait landscape and large fonts`() {
        for (landscape in listOf(false, true)) for (scale in listOf(1f, 1.6f)) {
            val ctx = context(scale, landscape)
            val options = IncludeConfigurationOptionsBinding.inflate(LayoutInflater.from(ctx))
            options.buttonMoreOptions.setText(R.string.ux_more_settings)
            val model = AdvancedOptions(options.buttonMoreOptions, options.optionsSummary, options.advancedContent, AdvancedOptionsState())
            model.render("执行 3 次 · 每次动作后等待 0.5 秒")
            val width = if (landscape) 480 else 328
            options.root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            options.root.layout(0, 0, width, options.root.measuredHeight)
            assertTrue(options.buttonMoreOptions.height >= 48)
            assertTrue(options.optionsSummary.top >= options.buttonMoreOptions.bottom)
            assertTrue(options.optionsSummary.height >= options.optionsSummary.layout.getLineBottom(options.optionsSummary.lineCount - 1))
            assertFalse(ctx.getString(R.string.execution_gesture_delay).contains("包含"))
            assertTrue(ctx.getString(R.string.config_after_action_delay_hint).contains("最后一次"))
        }
    }
}
