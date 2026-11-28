package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import androidx.appcompat.view.ContextThemeWrapper
import org.robolectric.annotation.GraphicsMode
import android.content.Context
import android.graphics.Point
import android.view.LayoutInflater
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigActionClickBinding
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigActionSwipeBinding
import com.xm.zidonghua.feature.smart.config.ui.common.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class AdvancedOptionsTests {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), com.xm.zidonghua.core.ui.R.style.AppTheme)
    private fun binding() = DialogConfigActionClickBinding.inflate(LayoutInflater.from(context))
    @Test fun `click mode stays in basic form while extra fields can be folded without losing values`() {
        val b = binding(); val state = AdvancedOptionsState()
        val options = AdvancedOptions(b.buttonMoreOptions, b.optionsSummary, b.advancedContent, state)
        options.render("执行7次")
        assertEquals(View.GONE, b.advancedContent.visibility)
        assertNotSame(b.advancedContent, b.fieldClickMode.root.parent)
        b.buttonMoreOptions.performClick()
        b.fieldRepeat.textField.setText("7")
        b.buttonMoreOptions.performClick(); b.buttonMoreOptions.performClick()
        assertEquals("7", b.fieldRepeat.textField.text.toString())
        assertEquals("执行7次", b.optionsSummary.text.toString())
    }
    @Test fun `invalid hidden options open and remain open when the view is recreated`() {
        val state = AdvancedOptionsState(); val b = binding()
        AdvancedOptions(b.buttonMoreOptions, b.optionsSummary, b.advancedContent, state).render("Invalid", true)
        assertEquals(View.VISIBLE, b.advancedContent.visibility)
        val recreated = binding()
        AdvancedOptions(recreated.buttonMoreOptions, recreated.optionsSummary, recreated.advancedContent, state)
        assertEquals(View.VISIBLE, recreated.advancedContent.visibility)
    }
    @Test fun `swipe options use the same folding behavior`() {
        val b = DialogConfigActionSwipeBinding.inflate(LayoutInflater.from(context))
        AdvancedOptions(b.buttonMoreOptions, b.optionsSummary, b.advancedContent, AdvancedOptionsState()).render("执行3次")
        assertEquals(View.GONE, b.advancedContent.visibility)
        b.buttonMoreOptions.performClick(); assertEquals(View.VISIBLE, b.advancedContent.visibility)
    }
    @Test fun `custom repeated clicks expose their interval and detected-coordinate offset without editing them`() {
        val click = Click(Identifier(databaseId=1), Identifier(databaseId=2), "Custom", 0, 42,
            Click.PositionType.ON_DETECTED_CONDITION, clickOffset=Point(3,7), repeatCount=7, repeatDelayMs=245)
        val original = click.copy()
        val summary = click.optionsSummary(context)
        assertTrue(summary.contains("7")); assertTrue(summary.contains("245")); assertTrue(summary.contains("3, 7"))
        assertEquals(original, click)
    }
}
