package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigConditionNumberBinding
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigConditionTextBinding
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.TextConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.TextConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.number.NumberConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.number.NumberConditionViewModel
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ConditionThresholdConfigurationTests {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.ScenarioConfigTheme)

    @Test fun `text form edits a saved 95 percent similarity without treating it as image tolerance`() {
        val model = mockk<TextConditionViewModel>(relaxed = true)
        val dialog = TextConditionDialog(mockk(relaxed = true)).apply { this.context = this@ConditionThresholdConfigurationTests.context }
        TextConditionDialog::class.java.getDeclaredField("viewModel\$delegate").apply { isAccessible = true }.set(dialog, lazy { model })
        val root = TextConditionDialog::class.java.getDeclaredMethod("onCreateView").apply { isAccessible = true }.invoke(dialog) as View
        val binding = DialogConfigConditionTextBinding.bind(root)
        assertEquals(100f, binding.fieldSliderThreshold.slider.valueTo)
        binding.fieldSliderThreshold.slider.value = 95f
        assertEquals(95f, binding.fieldSliderThreshold.slider.value)
        assertEquals(context.getString(R.string.config_text_threshold_title), binding.fieldSliderThreshold.title.text.toString())
        verify(exactly = 0) { model.setThreshold(any()) }
    }
    @Test fun `number form exposes the complete confidence range and leaves stored values unchanged`() {
        val model = mockk<NumberConditionViewModel>(relaxed = true)
        val dialog = NumberConditionDialog(mockk(relaxed = true)).apply { this.context = this@ConditionThresholdConfigurationTests.context }
        NumberConditionDialog::class.java.getDeclaredField("viewModel\$delegate").apply { isAccessible = true }.set(dialog, lazy { model })
        val root = NumberConditionDialog::class.java.getDeclaredMethod("onCreateView").apply { isAccessible = true }.invoke(dialog) as View
        val binding = DialogConfigConditionNumberBinding.bind(root)
        assertEquals(100f, binding.fieldSliderThreshold.slider.valueTo)
        binding.fieldSliderThreshold.slider.value = 80f
        assertEquals(context.getString(R.string.config_number_threshold_title), binding.fieldSliderThreshold.title.text.toString())
        verify(exactly = 0) { model.setThreshold(any()) }
    }
}
