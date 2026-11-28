package com.xm.zidonghua.feature.smart.config.ui.condition

import android.app.Application
import android.view.LayoutInflater
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.ui.databinding.IncludeInputFieldDropdownBinding
import com.xm.zidonghua.feature.smart.config.ui.event.RuleRandomizationEditor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 29], application = Application::class, qualifiers = "zh-rCN")
class RuleRandomizationEditorTests {
    @Test fun `selection shows the effective result and view recreation never overwrites the saved override`() {
        val app = ApplicationProvider.getApplicationContext<Application>().apply { setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme) }
        val binding = IncludeInputFieldDropdownBinding.inflate(LayoutInflater.from(app))
        var saved: Boolean? = null; var calls = 0
        val editor = RuleRandomizationEditor(binding) { saved = it; calls++ }
        editor.render(null, false)
        assertEquals("跟随场景（当前关闭）", binding.textField.text.toString())
        assertTrue(binding.textLayout.helperText.toString().contains("已关闭"))
        assertEquals(0, calls)
        binding.textField.onItemClickListener!!.onItemClick(null, null, 1, 0)
        editor.render(saved, false)
        assertEquals(true, saved)
        assertTrue(binding.textLayout.helperText.toString().contains("已开启"))
        binding.textField.onItemClickListener!!.onItemClick(null, null, 2, 0)
        editor.render(saved, true)
        assertEquals(false, saved)
        assertEquals("关闭", binding.textField.text.toString())
        assertTrue(binding.textLayout.helperText.toString().contains("已关闭"))
        binding.textField.onItemClickListener!!.onItemClick(null, null, 0, 0)
        editor.render(saved, true)
        assertNull(saved)
        assertEquals("跟随场景（当前开启）", binding.textField.text.toString())
        val recreated = RuleRandomizationEditor(binding) { fail("Recreating a selector must not save a value") }
        recreated.render(false, true)
        assertEquals("关闭", binding.textField.text.toString())
        assertEquals(3, calls)
    }
}
