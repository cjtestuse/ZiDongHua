package com.xm.zidonghua.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.xm.zidonghua.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogEventConfigBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[29],application=Application::class,qualifiers="zh-rCN-mdpi")
class ActionDiscoverabilityTests {
    @Test fun `rule condition and action commands remain readable and do not overlap at phone widths`() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        for(width in listOf(320,360,427)) for(scale in listOf(1f,1.3f)) {
            val config=Configuration(app.resources.configuration).apply {fontScale=scale;screenWidthDp=width;screenHeightDp=720}
            val context=ContextThemeWrapper(app.createConfigurationContext(config),R.style.ScenarioConfigTheme)
            val b=DialogEventConfigBinding.inflate(LayoutInflater.from(context))
            b.conditionsCard.conditionsHeader.conditionsTitle.text="开始条件（12）";b.actionsHeader.actionsTitle.text="执行动作（123）"
            b.root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY))
            b.root.layout(0,0,width,720)
            fun rect(v:View)=Rect(0,0,v.width,v.height).also {b.root.offsetDescendantRectToMyCoords(v,it)}
            val groups=listOf(listOf(b.conditionsCard.conditionsHeader.buttonManageConditions,b.conditionsCard.conditionsHeader.buttonAddConditions),
                listOf(b.actionsHeader.buttonManageActions,b.actionsHeader.buttonRecordActions,b.actionsHeader.buttonAddActions))
            for(buttons in groups) {
                for(button in buttons) {
                    assertFalse("A command must have a visible name",button.text.isNullOrBlank())
                    assertTrue("Minimum tap target",button.height>=48 && button.width>=48)
                    assertTrue("Command clipped horizontally",rect(button).left>=0 && rect(button).right<=width)
                    assertEquals("A command name must not be ellipsized",0,button.layout?.getEllipsisCount(0) ?: 0)
                }
                for(i in buttons.indices) for(j in i+1 until buttons.size)
                    assertFalse("Commands overlap at $width / $scale",Rect.intersects(rect(buttons[i]),rect(buttons[j])))
            }
            assertEquals("管理",b.actionsHeader.buttonManageActions.text.toString())
            assertEquals("新增",b.actionsHeader.buttonAddActions.text.toString())
            assertEquals("录制",b.actionsHeader.buttonRecordActions.text.toString())
        }
    }
}
