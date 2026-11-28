package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.ui.views.EditorListHeader
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.ContentRuleListBinding
import com.xm.zidonghua.feature.smart.config.databinding.DialogActionsBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[29], application=Application::class, qualifiers="w640dp-h320dp-land-mdpi")
class LandscapeListViewportTests {
    private fun context(fontScale:Float):ContextThemeWrapper {
        val app=ApplicationProvider.getApplicationContext<Application>()
        return ContextThemeWrapper(app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            orientation=Configuration.ORIENTATION_LANDSCAPE;this.fontScale=fontScale;setLocale(Locale.SIMPLIFIED_CHINESE)
        }),com.xm.zidonghua.core.ui.R.style.AppTheme)
    }
    private fun measure(root:View,width:Int,height:Int) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
        root.layout(0,0,width,height)
    }
    @Test fun `expanded tools and timing advice cannot consume the rule list viewport`() {
        for(font in listOf(1f,1.5f)) for(height in listOf(160,240,320)) {
            val b=ContentRuleListBinding.inflate(LayoutInflater.from(context(font)))
            b.buttonRunResult.visibility=View.VISIBLE
            b.batchEditor.batchNormal.visibility=View.GONE;b.batchEditor.batchSelection.visibility=View.VISIBLE
            b.batchEditor.batchCount.text="已选 3／5 项"
            b.actionTimingHint.root.visibility=View.VISIBLE;b.actionTimingHint.timingGapTitle.text="规则1 → 2 · 动作衔接"
            measure(b.root,400,height)
            assertTrue("Rules lost their viewport at $height/font=$font",b.loadableList.root.height>=minOf(120,height/2))
            val header=(b.root as ViewGroup).getChildAt(0) as EditorListHeader
            assertTrue(header.height>0)
            header.scrollTo(0,header.getChildAt(0).height-header.height)
            if (header.getChildAt(0).height > header.height) assertTrue("Auxiliary controls cannot scroll",header.scrollY>0)
        }
    }
    @Test fun `landscape creation footer is outside action rows and header stays one line`() {
        for(font in listOf(1f,1.5f)) {
            val b=DialogActionsBinding.inflate(LayoutInflater.from(context(font)))
            b.layoutTopBar.buttonCopy.visibility=View.VISIBLE;b.layoutTopBar.buttonDelete.visibility=View.VISIBLE;b.layoutTopBar.buttonSave.visibility=View.VISIBLE
            b.layoutTopBar.dialogTitle.text="动作列表"
            b.creationButtons.root.visibility=View.VISIBLE;b.creationButtons.buttonRecord.visibility=View.VISIBLE
            b.actionTimingHint.root.visibility=View.VISIBLE;b.actionTimingHint.timingGapTitle.text="第1 → 2步 · 动作衔接"
            measure(b.root,480,320)
            fun rect(v:View)=Rect(0,0,v.width,v.height).also {b.root.offsetDescendantRectToMyCoords(v,it)}
            assertEquals(LinearLayout.HORIZONTAL,b.creationButtons.root.orientation)
            assertTrue(rect(b.layoutLoadableList.root).bottom<=rect(b.creationButtons.root).top)
            // Expanded advice and 1.5x text may share the remaining height. A 72dp row plus
            // its spacing must stay visible, while the independent auxiliary area can scroll.
            assertTrue("font=$font list=${b.layoutLoadableList.root.height} header=${b.layoutTopBar.root.height} footer=${b.creationButtons.root.height}", b.layoutLoadableList.root.height>=80)
            assertEquals(rect(b.layoutTopBar.buttonCopy).centerY(),rect(b.layoutTopBar.buttonSave).centerY())
        }
    }
}
