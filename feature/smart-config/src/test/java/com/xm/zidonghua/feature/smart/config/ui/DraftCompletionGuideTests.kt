package com.xm.zidonghua.feature.smart.config.ui

import android.app.Activity
import android.app.Application
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import com.xm.zidonghua.core.ui.validation.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigActionClickBinding
import com.xm.zidonghua.feature.smart.config.ui.common.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[29],application=Application::class,qualifiers="zh-rCN")
class DraftCompletionGuideTests {
    private val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),com.xm.zidonghua.core.ui.R.style.AppTheme)
    private fun form(): DialogConfigActionClickBinding {
        val b=DialogConfigActionClickBinding.inflate(LayoutInflater.from(context))
        b.layoutTopBar.buttonSave.visibility=View.VISIBLE
        b.layoutTopBar.buttonSave.isEnabled=false
        b.layoutTopBar.setDraftCompletion()
        return b
    }
    @Test fun `unfilled forms show red errors and required labels immediately without interaction`() {
        val b=form();b.fieldName.setLabel(R.string.generic_name);b.fieldName.setError(true)
        DraftCompletionGuide(b.layoutTopBar).refresh()
        assertNotNull(b.fieldName.textLayout.error)
        assertTrue(b.fieldName.textLayout.hint.toString().contains("必填"))
        assertEquals(1,b.root.configurationIssues().size)
        assertTrue(b.layoutTopBar.completionGuide.text.toString().contains("名称"))
        assertEquals(View.VISIBLE,b.layoutTopBar.completionGuide.visibility)
        assertFalse(b.layoutTopBar.buttonSave.isEnabled)
    }
    @Test fun `jumping to an invalid advanced field reveals the actual error and unfolds its container`() {
        val b=form();val state=AdvancedOptionsState()
        AdvancedOptions(b.buttonMoreOptions,b.optionsSummary,b.advancedContent,state)
        b.fieldRepeatDelay.setLabel(R.string.execution_gesture_delay)
        b.fieldRepeatDelay.textLayout.validationError="Duration invalid"
        val issue=b.root.configurationIssues().single()
        assertFalse(state.expanded);issue.reveal()
        assertTrue(state.expanded)
        assertEquals("Duration invalid",b.fieldRepeatDelay.textLayout.error.toString())
    }
    @Test fun `inactive hidden fields do not become unrelated requirements`() {
        val b=form();b.fieldPressDuration.textLayout.validationError="Invalid duration"
        b.fieldPressDuration.root.visibility=View.GONE
        assertTrue(b.root.configurationIssues().isEmpty())
    }
    @Test fun `correction removes the requirement and a valid form hides the guide`() {
        val b=form();b.fieldName.setError(true)
        assertNotNull(b.fieldName.textLayout.error)
        b.fieldName.setError(false);b.layoutTopBar.buttonSave.isEnabled=true
        DraftCompletionGuide(b.layoutTopBar).refresh()
        assertTrue(b.root.configurationIssues().isEmpty())
        assertNull(b.fieldName.textLayout.error)
        assertEquals(View.GONE,b.layoutTopBar.completionGuide.visibility)
    }
}
