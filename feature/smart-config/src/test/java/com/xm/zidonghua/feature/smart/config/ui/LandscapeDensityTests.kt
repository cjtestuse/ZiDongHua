package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.*
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.bind
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.toUiRule
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.compactLandscapeTools
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.setLandscapeSelection
import io.mockk.mockk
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
class LandscapeDensityTests {
    private fun context(font:Float=1f):ContextThemeWrapper {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val config=Configuration(app.resources.configuration).apply {
            orientation=Configuration.ORIENTATION_LANDSCAPE;fontScale=font;setLocale(Locale.SIMPLIFIED_CHINESE)
        }
        return ContextThemeWrapper(app.createConfigurationContext(config),R.style.ScenarioConfigTheme)
    }
    private fun measure(root:View,width:Int,height:Int=0) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height,if(height==0) View.MeasureSpec.UNSPECIFIED else View.MeasureSpec.EXACTLY))
        root.layout(0,0,width,root.measuredHeight)
    }
    private fun rect(root:View,view:View)=Rect(0,0,view.width,view.height).also {(root as ViewGroup).offsetDescendantRectToMyCoords(view,it)}
    private fun event()=RuleEvent(Identifier(databaseId=1),Identifier(databaseId=2),"检查目标并执行点击",AND,
        actions=listOf(mockk<Action>()),repeatCount=7,actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.COUNT,5))

    @Test fun `short landscape rows keep independent group and trigger counts without forced line breaks`() {
        val b=ItemScreenEventBinding.inflate(LayoutInflater.from(context()))
        b.bind(event().toUiRule(false),true,itemClickedListener={})
        assertEquals("直接开始 · 1动作 · 5遍 · 触发7次",b.textExecutionSummary.text.toString())
        measure(b.root,360)
        assertEquals("min=${b.root.minimumHeight} padding=${b.root.paddingTop}/${b.root.paddingBottom} title=${b.textName.height}/${b.textName.textSize} summary=${b.textExecutionSummary.width}x${b.textExecutionSummary.height} lines=${b.textExecutionSummary.layout.lineCount}/${b.textExecutionSummary.textSize}",72,b.root.height)
        assertTrue(b.btnStart.width>=48 && b.btnStart.height>=48)
        val action=ItemActionBinding.inflate(LayoutInflater.from(context()))
        action.itemName.text="1. 等待";action.itemDescription.text="延迟 500ms"
        measure(action.root,360);assertEquals(72,action.root.height)
    }
    @Test fun `multiple condition summaries retain the AND or OR distinction and full accessible detail`() {
        val b=ItemScreenEventBinding.inflate(LayoutInflater.from(context()))
        val condition=com.xm.zidonghua.core.domain.model.condition.ScreenCondition.Text(
            Identifier(databaseId=3),Identifier(databaseId=1),"文字条件",90,true,0,"示例文字",Rect(0,0,40,40),
            com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet.CHINESE_SIMPLIFIED)
        val rule=event().copy(conditions=listOf(condition,condition.copy(id=Identifier(databaseId=4))))
        b.bind(rule.toUiRule(false),true,itemClickedListener={})
        assertTrue(b.textExecutionSummary.text.toString().startsWith("全部2条件"))
        assertTrue(b.textExecutionSummary.contentDescription.toString().contains("示例文字"))
        b.bind(rule.copy(conditionOperator=com.xm.zidonghua.core.domain.model.OR).toUiRule(false),true,itemClickedListener={})
        assertTrue(b.textExecutionSummary.text.toString().startsWith("任一2条件"))
    }
    @Test fun `long summaries and larger fonts grow without cutting off the text vertically`() {
        for(font in listOf(1f,1.3f,1.5f)) for(width in listOf(300,360,428)) {
            val b=ItemScreenEventBinding.inflate(LayoutInflater.from(context(font)))
            b.bind(event().copy(enabledOnStart=false,isRepeatInfinite=true,
                actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.UNTIL)).toUiRule(true),true,itemClickedListener={})
            measure(b.root,width)
            assertTrue(b.textExecutionSummary.text.toString().contains("不限触发"))
            assertTrue("Summary clipped at $width/$font",b.textExecutionSummary.bottom<=b.root.height-b.root.paddingBottom)
            assertTrue(b.root.height>=72)
            assertTrue(b.textExecutionSummary.height>=b.textExecutionSummary.layout.height)
        }
    }
    @Test fun `normal tools share a row and large text wraps while every command remains reachable`() {
        for(font in listOf(1f,1.5f)) for(width in listOf(320,364,428)) {
            val b=ContentRuleListBinding.inflate(LayoutInflater.from(context(font)))
            b.compactLandscapeTools();b.buttonCounters.text="计数器（12）"
            b.buttonRunResult.visibility=View.VISIBLE;b.batchEditor.batchUndo.visibility=View.VISIBLE
            measure(b.root,width,320)
            val tools=b.root.findViewById<ViewGroup>(R.id.landscape_rule_tools)
            if(font==1f && width>=364) assertEquals("Tools still occupy two rows",48,tools.height)
            val commands=listOf(b.buttonCounters,b.buttonRunResult,b.batchEditor.batchStart,b.batchEditor.batchUndo)
            for(v in commands) {
                val bounds=rect(tools,v)
                assertTrue("Control outside tools: $bounds at $width/$font",bounds.left>=0 && bounds.right<=tools.width && bounds.top>=0 && bounds.bottom<=tools.height)
                assertTrue("Touch target shrank",v.width>=48 && v.height>=48)
            }
            for(i in commands.indices) for(j in i+1 until commands.size)
                assertFalse("Tool controls overlap",Rect.intersects(rect(tools,commands[i]),rect(tools,commands[j])))
            assertTrue(b.loadableList.root.height>=120)
        }
    }
    @Test fun `rail stays narrow with readable labels and accessible navigation targets`() {
        for(font in listOf(1f,1.5f)) {
            val context=context(font)
            val b=com.xm.zidonghua.core.common.overlays.databinding.DialogBaseNavBarBinding.inflate(LayoutInflater.from(context))
            val rail=requireNotNull(b.navBar);rail.inflateMenu(R.menu.menu_scenario_config)
            rail.menu.findItem(R.id.page_config).setTitle(R.string.compact_settings_label)
            measure(b.root,428,320)
            assertEquals(64,rail.width)
            for(id in listOf(R.id.page_rules,R.id.page_config)) {
                val item=rail.findViewById<View>(id)
                assertTrue(item.width>=48 && item.height>=48)
            }
        }
    }
    @Test fun `selection removes unrelated landscape tools and restores them on exit`() {
        val b=ContentRuleListBinding.inflate(LayoutInflater.from(context()))
        b.compactLandscapeTools();b.batchEditor.batchNormal.visibility=View.GONE
        b.batchEditor.batchSelection.visibility=View.VISIBLE;b.setLandscapeSelection(true)
        measure(b.root,428,240)
        assertEquals(View.GONE,b.root.findViewById<View>(R.id.landscape_rule_tools).visibility)
        assertTrue(b.loadableList.root.height>=120)
        assertEquals(48,b.batchEditor.batchClose.height)
        b.setLandscapeSelection(false)
        assertEquals(View.VISIBLE,b.root.findViewById<View>(R.id.landscape_rule_tools).visibility)
    }
    @Test fun `short large-font selection shows both command rows while retaining one usable list row`() {
        val b=ContentRuleListBinding.inflate(LayoutInflater.from(context(1.5f)))
        b.compactLandscapeTools();b.batchEditor.batchNormal.visibility=View.GONE
        b.batchEditor.batchSelection.visibility=View.VISIBLE;b.batchEditor.batchCount.text="已选 8／8 项"
        b.batchEditor.batchAll.text="取消全选";b.setLandscapeSelection(true)
        measure(b.root,356,176)
        val header=(b.root as ViewGroup).getChildAt(0)
        for(v in listOf(b.batchEditor.batchClose,b.batchEditor.batchAll,b.batchEditor.batchCopy,b.batchEditor.batchMove,b.batchEditor.batchDelete)) {
            val bounds=rect(b.root,v)
            assertTrue("Selection command clipped: $bounds / ${header.height}; count=${rect(b.root,b.batchEditor.batchCount)} lines=${b.batchEditor.batchCount.layout.lineCount} padding=${b.batchEditor.batchSelection.paddingTop}/${b.batchEditor.batchSelection.paddingBottom} close=${rect(b.root,b.batchEditor.batchClose)}",bounds.top>=0 && bounds.bottom<=header.height)
            assertTrue(v.width>=48 && v.height>=48)
        }
        assertTrue(b.loadableList.root.height>=80)
    }
    @Test fun `section titles and commands align in one row when there is room and wrap without overlap`() {
        for(font in listOf(1f,1.5f)) for(width in listOf(320,428)) {
            val b=IncludeRuleActionsHeaderBinding.inflate(LayoutInflater.from(context(font)))
            b.actionsTitle.text="执行动作（123）"
            measure(b.root,width)
            val controls=listOf(b.actionsTitle,b.buttonManageActions,b.buttonRecordActions,b.buttonAddActions)
            for(v in controls) {
                assertTrue(rect(b.root,v).left>=0 && rect(b.root,v).right<=width)
                assertTrue(rect(b.root,v).bottom<=b.root.height)
                assertTrue(v.height>=v.layout.height)
            }
            for(i in controls.indices) for(j in i+1 until controls.size)
                assertFalse("Section header overlaps at $width/$font",Rect.intersects(rect(b.root,controls[i]),rect(b.root,controls[j])))
            if(font==1f && width==428) assertTrue("Section still stacks its commands",b.root.height<=56)
        }
    }
    @Test fun `condition and counter footers cannot cover the last list row`() {
        val inflater=LayoutInflater.from(context())
        val conditions=DialogTriggerConditionsBinding.inflate(inflater)
        conditions.creationButtons.root.visibility=View.VISIBLE;measure(conditions.root,428,240)
        assertTrue(rect(conditions.root,conditions.layoutLoadableList.root).bottom<=rect(conditions.root,conditions.creationButtons.root).top)
        val counters=DialogBaseListBinding.inflate(inflater)
        counters.floatingButtonsLayout.visibility=View.VISIBLE;measure(counters.root,428,240)
        assertTrue(rect(counters.root,counters.layoutLoadableList.root).bottom<=rect(counters.root,counters.floatingButtonsLayout).top)
    }
}
