package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.text.Layout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.ui.bindings.fields.*
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputWithCheckboxBinding
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[29],application=Application::class,qualifiers="zh-rCN-mdpi")
class SupportingTextLayoutTests {
    private fun context(scale:Float):ContextThemeWrapper {
        val app=ApplicationProvider.getApplicationContext<Application>()
        return ContextThemeWrapper(app.createConfigurationContext(Configuration(app.resources.configuration).apply {fontScale=scale}),
            com.xm.zidonghua.core.ui.R.style.AppTheme)
    }
    private fun measure(root:View,width:Int,wrapContent:Boolean=false) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1280,
            if(wrapContent) View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY))
        root.layout(0,0,width,root.measuredHeight)
    }
    @Test fun `duration instructions use the entire pair width instead of wrapping a final character in the numeric column`() {
        for(width in listOf(320,360,427)) for(scale in listOf(1f,1.3f)) {
            val ctx=context(scale);val inflater=LayoutInflater.from(ctx)
            val pause=DialogConfigActionPauseBinding.inflate(inflater)
            val timer=DialogConfigConditionTimerBinding.inflate(inflater)
            val rule=DialogEventConfigBinding.inflate(inflater).apply {
                executionOptionsContent.visibility=View.VISIBLE;cooldownHint.visibility=View.VISIBLE
            }
            val cases=listOf(Triple(pause.root,pause.durationHint,pause.editPauseDurationLayout.root),
                Triple(timer.root,timer.durationHint,timer.editDurationLayout.root),
                Triple(rule.root,rule.cooldownHint,rule.editCooldownValue.root))
            for((root,hint,value) in cases) {
                measure(root,width)
                assertTrue("Instructions still confined to half a row at $width / $scale",hint.width>value.width)
                assertEquals("Short guidance split at $width / $scale: ${hint.text}",1,hint.lineCount)
                assertEquals(ctx.getString(R.string.config_duration_hint),hint.text.toString())
                assertNull(hint.ellipsize)
            }
        }
    }
    @Test fun `paired button guidance remains full width and can grow without hiding errors or text`() {
        for(width in listOf(320,360)) for(scale in listOf(1f,1.6f)) {
            val ctx=context(scale);val b=IncludeFieldTextInputWithCheckboxBinding.inflate(LayoutInflater.from(ctx))
            b.setupExecutionCount(R.string.ux_single_action_repeat,{},{});b.updateExecutionCount(1,false)
            b.setSupportingText(ctx.getString(R.string.ux_single_action_repeat_hint))
            measure(b.root,width,wrapContent=true)
            val hint=b.supportingText
            assertNull(b.editTextFieldLayout.helperText)
            assertTrue(hint.width>b.editTextFieldLayout.width)
            assertTrue("Guidance overlaps controls at $width / $scale: hint=${hint.top}..${hint.bottom}, input=${b.editTextFieldLayout.top}..${b.editTextFieldLayout.bottom}, button=${b.buttonCheckbox.top}..${b.buttonCheckbox.bottom}, root=${b.root.height}",hint.top>=maxOf(b.editTextFieldLayout.bottom,b.buttonCheckbox.bottom))
            assertNull(hint.ellipsize)
            assertTrue(hint.height>=hint.layout.getLineBottom(hint.lineCount-1))
            assertTrue("Supporting text introduced an empty panel",b.root.height<1280)
            b.updateExecutionCount(0,false);measure(b.root,width,wrapContent=true)
            assertNotNull(b.editTextFieldLayout.error)
            assertTrue("Error overlaps guidance at $width / $scale: hintTop=${hint.top}, inputBottom=${b.editTextFieldLayout.bottom}, rootHeight=${b.root.height}",hint.top>=b.editTextFieldLayout.bottom)
            val invalidHeight=b.root.height
            b.updateExecutionCount(1,false);measure(b.root,width,wrapContent=true)
            assertNull(b.editTextFieldLayout.error)
            assertFalse("Corrected fields retain an empty error caption",b.editTextFieldLayout.isErrorEnabled)
            assertTrue("Corrected fields retain blank space",b.root.height<invalidHeight)
            b.setSupportingText(null);assertEquals(View.GONE,hint.visibility)
        }
    }
    @Test fun `multiline supporting text balances lines instead of leaving an isolated final character`() {
        val ctx=context(1f)
        val b=IncludeFieldTextInputWithCheckboxBinding.inflate(LayoutInflater.from(ctx))
        b.setSupportingText(ctx.getString(R.string.ux_rule_trigger_hint))
        measure(b.root,360,wrapContent=true)
        val hint=b.supportingText
        assertEquals(Layout.BREAK_STRATEGY_BALANCED,hint.breakStrategy)
        assertTrue(hint.lineCount>1)
        val last=hint.lineCount-1
        assertTrue("Last line has only a dangling character",hint.layout.getLineEnd(last)-hint.layout.getLineStart(last)>3)
        assertNull(hint.ellipsize)
        val description=LayoutInflater.from(ctx).inflate(com.xm.zidonghua.core.ui.R.layout.include_title_and_description,null)
            .findViewById<TextView>(com.xm.zidonghua.core.ui.R.id.description)
        assertEquals(Layout.BREAK_STRATEGY_BALANCED,description.breakStrategy)
    }
}
