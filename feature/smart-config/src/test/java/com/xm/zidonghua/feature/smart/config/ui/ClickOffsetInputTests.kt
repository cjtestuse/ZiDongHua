package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.graphics.Point
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigClickOnConditionOffsetBinding
import com.xm.zidonghua.feature.smart.config.ui.action.click.offset.*
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ClickOffsetInputTests {
    @Test fun `cleared offsets cannot save old values and preview dragging updates the focused coordinate`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.ScenarioConfigTheme)
        val model = mockk<ClickOffsetViewModel>(relaxed = true)
        every { model.getOffsetMaxBoundsX() } returns -100..100
        every { model.getOffsetMaxBoundsY() } returns -100..100
        val dialog = ClickOffsetDialog().apply { this.context = context }
        ClickOffsetDialog::class.java.getDeclaredField("viewModel\$delegate").apply { isAccessible = true }.set(dialog, lazy { model })
        val root = ClickOffsetDialog::class.java.getDeclaredMethod("onCreateView").apply { isAccessible = true }.invoke(dialog) as View
        val binding = DialogConfigClickOnConditionOffsetBinding.bind(root)
        val update = ClickOffsetDialog::class.java.getDeclaredMethod("updateClickOffset", ClickOffsetState::class.java).apply { isAccessible = true }
        update.invoke(dialog, ClickOffsetState(Point(1, 2), ClickOffsetUpdateType.INITIAL))
        assertTrue(binding.layoutTopBar.buttonSave.isEnabled)
        binding.fieldX.textField.requestFocus()
        binding.fieldX.textField.setText("")
        assertFalse(binding.layoutTopBar.buttonSave.isEnabled)
        assertNotNull(binding.fieldX.textLayout.error)
        binding.fieldX.textField.setText("-")
        assertFalse(binding.layoutTopBar.buttonSave.isEnabled)
        binding.fieldX.textField.setText("101")
        assertEquals("101", binding.fieldX.textField.text.toString())
        assertFalse(binding.layoutTopBar.buttonSave.isEnabled)
        binding.fieldX.textField.setText("-10")
        assertTrue(binding.layoutTopBar.buttonSave.isEnabled)
        verify { model.setClickOffsetX(-10, ClickOffsetUpdateType.TEXT_INPUT) }
        update.invoke(dialog, ClickOffsetState(Point(20, -30), ClickOffsetUpdateType.VIEW))
        assertEquals("20", binding.fieldX.textField.text.toString())
        assertEquals("-30", binding.fieldY.textField.text.toString())
        assertTrue(binding.layoutTopBar.buttonSave.isEnabled)
    }
}
