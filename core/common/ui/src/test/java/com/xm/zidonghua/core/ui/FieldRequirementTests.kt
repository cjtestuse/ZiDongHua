package com.xm.zidonghua.core.ui

import android.app.Application
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.color.MaterialColors
import com.xm.zidonghua.core.ui.bindings.fields.*
import com.xm.zidonghua.core.ui.databinding.IncludeFieldSelectorBinding
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputBinding
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputWithCheckboxBinding
import com.xm.zidonghua.core.ui.validation.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,qualifiers="zh-rCN-mdpi")
class FieldRequirementTests {
    private val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),R.style.AppTheme)
    private val inflater get()=LayoutInflater.from(context)
    private val errorColor get()=MaterialColors.getColor(context,androidx.appcompat.R.attr.colorError,0)

    @Test fun `missing mandatory values show a red marker that disappears after correction`() {
        val b=IncludeFieldTextInputBinding.inflate(inflater)
        b.root.hint="名称";b.setError(true)
        assertEquals("名称 · 必填",b.root.hint.toString())
        assertEquals("必填",b.root.error.toString())
        assertEquals("名称",b.root.configurationIssues().single().label)
        val hint=b.root.hint as Spanned
        assertEquals(errorColor,hint.getSpans(0,hint.length,ForegroundColorSpan::class.java).single().foregroundColor)
        b.textField.setText("测试名称");b.setError(false)
        assertNull(b.root.error);assertTrue(b.root.configurationIssues().isEmpty())
        repeat(5){b.setError(false)}
        assertEquals("名称",b.root.hint.toString())
        b.textField.setText("");b.setError(true)
        assertEquals("名称 · 必填",b.root.hint.toString())
        assertEquals("名称",b.root.configurationIssues().single().label)
    }
    @Test fun `conditional required and optional fields can switch without stale labels`() {
        val b=IncludeFieldTextInputBinding.inflate(inflater);b.root.hint="组件"
        b.root.setRequiredField(false,optional=true);b.root.validationError=null
        assertEquals("组件 · 可选",b.root.hint.toString())
        b.root.setRequiredField(true);b.setError(true)
        assertEquals("组件 · 必填",b.root.hint.toString())
        b.root.setRequiredField(false,optional=true);b.setError(false)
        assertNull(b.root.error);assertEquals("组件 · 可选",b.root.hint.toString())
    }
    @Test fun `selector errors are red and clearing them restores the plain label`() {
        val b=IncludeFieldSelectorBinding.inflate(inflater)
        b.setTitle("点击位置");b.setDescription("请选择位置");b.setError(true)
        assertEquals("点击位置 · 必填",b.titleAndDescription.title.text.toString())
        assertEquals(errorColor,b.titleAndDescription.title.currentTextColor)
        assertEquals(errorColor,b.titleAndDescription.description.currentTextColor)
        assertEquals(1,b.root.configurationIssues().size)
        b.setError(false)
        assertEquals("点击位置",b.titleAndDescription.title.text.toString())
        assertEquals(MaterialColors.getColor(context,com.google.android.material.R.attr.colorOnSurface,0),b.titleAndDescription.title.currentTextColor)
        assertTrue(b.root.configurationIssues().isEmpty())
        b.setTitle("新位置");b.setError(false)
        assertEquals("新位置",b.titleAndDescription.title.text.toString())
        b.setError(true);assertEquals("新位置 · 必填",b.titleAndDescription.title.text.toString())
    }
    @Test fun `optional empty selectors remain valid and unmarked`() {
        val b=IncludeFieldSelectorBinding.inflate(inflater)
        b.setTitle("直接开始");b.setError(false,required=false)
        assertEquals("直接开始",b.titleAndDescription.title.text.toString())
        assertTrue(b.root.configurationIssues().isEmpty())
    }
    @Test fun `checkbox input errors participate in the same guide without requiring focus`() {
        val b=IncludeFieldTextInputWithCheckboxBinding.inflate(inflater)
        b.editTextFieldLayout.hint="广播动作";b.setError(true)
        assertEquals("广播动作 · 必填",b.editTextFieldLayout.hint.toString())
        assertNotNull(b.editTextFieldLayout.error);assertEquals(1,b.root.configurationIssues().size)
        b.setError(false);assertTrue(b.root.configurationIssues().isEmpty())
        assertEquals("广播动作",b.editTextFieldLayout.hint.toString())
    }
    @Test fun `unlimited and hidden values never produce unrelated missing requirements`() {
        val b=IncludeFieldTextInputWithCheckboxBinding.inflate(inflater)
        b.setupExecutionCount(R.string.input_field_label_scenario_name,{},{});b.updateExecutionCount(0,true)
        assertFalse(b.editTextFieldLayout.hint.toString().contains("必填"));assertTrue(b.root.configurationIssues().isEmpty())
        b.updateExecutionCount(0,false);assertNotNull(b.editTextFieldLayout.error)
        b.root.visibility=View.GONE;assertTrue(b.root.configurationIssues().isEmpty())
    }
    @Test fun `valid defaults and filled invalid values do not look like missing fields`() {
        val b=IncludeFieldTextInputBinding.inflate(inflater)
        b.root.hint="等待时长";b.textField.setText("500");b.root.setRequiredField(true);b.setError(false)
        assertEquals("等待时长",b.root.hint.toString())
        b.textField.setText("0");b.root.validationError="请输入大于 0 的值"
        assertEquals("等待时长",b.root.hint.toString())
        assertEquals("请输入大于 0 的值",b.root.error.toString())
        assertEquals("等待时长",b.root.configurationIssues().single().label)
        b.textField.setText("  ");b.setError(true)
        assertEquals("等待时长 · 必填",b.root.hint.toString())
    }
}
