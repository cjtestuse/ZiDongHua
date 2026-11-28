package com.xm.zidonghua.ui

import android.app.Application
import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.dialog.implementation.ChoiceAdapter
import com.xm.zidonghua.core.common.overlays.dialog.implementation.DialogChoice
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.databinding.ItemScreenEventBinding
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.bind
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.toUiRule
import com.xm.zidonghua.databinding.*
import com.xm.zidonghua.scenarios.list.adapter.*
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = MaterialUiTestApplication::class, qualifiers = "zh-rCN-w320dp-h640dp-mdpi")
class ProductInteractionTests {
    private val context: Context get() = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)

    @Test fun `tapping a scene configures it and long press edits metadata`() {
        var edits = 0; var copies = 0; var deletes = 0; var configurations = 0
        val b = ItemSmartScenarioBinding.inflate(LayoutInflater.from(context))
        val item = ScenarioListUiState.Item.ScenarioItem.Valid.Scene(
            ScenarioSummary(Identifier(databaseId = 18), "Daily", 500, eventCount = 4), null, 0, 0)
        SmartScenarioViewHolder(b, { configurations++ }, { edits++ }, { copies++ }, { deletes++ }, {}).onBind(item)
        b.root.performClick()
        assertEquals(1, configurations); assertEquals(0, edits); assertEquals(0, copies); assertEquals(0, deletes)
        b.root.performLongClick(); assertEquals(1, edits)
        assertTrue(b.scenarioSummary.text.contains("4"))
    }

    @Test fun `empty scene configuration never dispatches opening or deletion`() {
        var edits = 0; var configurations = 0
        val b = ItemEmptyScenarioBinding.inflate(LayoutInflater.from(context))
        val item = ScenarioListUiState.Item.ScenarioItem.Empty.Scene(
            ScenarioSummary(Identifier(databaseId = 19), "Empty", 500), null, 0, 0)
        EmptyScenarioHolder(b, { configurations++ }, { edits++ }, { fail("Unexpected deletion") }, {}).onBind(item)
        b.root.performClick()
        assertEquals(1, configurations); assertEquals(0, edits)
        assertTrue(b.scenarioHint.text.isNotBlank())
        assertTrue(b.scenarioSummary.text.isNotBlank())
    }

    @Test fun `choices keep their original order selected object and disabled state`() {
        val ctx = context
        val first = DialogChoice(R.string.product_edit_info, R.string.product_edit_info, R.drawable.ic_smart)
        val disabled = DialogChoice(R.string.product_delete, enabled = false)
        var selected: DialogChoice? = null
        val adapter = ChoiceAdapter(listOf(first, disabled)) { selected = it }
        assertEquals(2, adapter.itemCount)
        val holder = adapter.onCreateViewHolder(FrameLayout(ctx), adapter.getItemViewType(0))
        adapter.onBindViewHolder(holder, 0); holder.itemView.performClick()
        assertSame(first, selected)
        val blocked = adapter.onCreateViewHolder(FrameLayout(ctx), adapter.getItemViewType(1))
        adapter.onBindViewHolder(blocked, 1); blocked.itemView.performClick()
        assertSame(first, selected)
        assertFalse(blocked.itemView.isEnabled)
        assertEquals(2, adapter.itemCount)
    }

    @Test fun `rule overview keeps management and direct add visible while execution options are disclosed`() {
        val root = LayoutInflater.from(context).inflate(R.layout.dialog_event_config, null)
        for (id in listOf(R.id.button_manage_conditions, R.id.button_add_conditions, R.id.button_manage_actions, R.id.button_add_actions, R.id.button_execution_options))
            assertEquals(View.VISIBLE, root.findViewById<View>(id).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.execution_options_content).visibility)
    }

    @Test fun `compact rule summary separates definition from execution and retains the trigger limit`() {
        val id=Identifier(databaseId=10)
        val rule=RuleEvent(id,Identifier(databaseId=1),"打开应用",AND,
            actions=listOf(Pause(Identifier(databaseId=11),id,"等待",0,100)), repeatCount=3)
        val b=ItemScreenEventBinding.inflate(LayoutInflater.from(context))
        var opened:RuleEvent?=null
        b.bind(rule.toUiRule(false),true,itemClickedListener={opened=it})
        val summary=b.textExecutionSummary.text.toString()
        assertTrue(summary.contains("1 个动作"))
        assertTrue(summary.contains(context.getString(R.string.ux_direct_start)))
        assertTrue(summary.contains(context.getString(R.string.rule_row_trigger_limit,3)))
        assertTrue(summary.contains(context.getString(R.string.ux_mode_once_summary)))
        assertTrue(summary.contains("\n"))
        b.root.performClick();assertSame(rule,opened)
        b.root.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.AT_MOST))
        b.root.layout(0,0,b.root.measuredWidth,b.root.measuredHeight)
        assertTrue(b.textExecutionSummary.bottom<=b.root.height)
        assertTrue(b.btnStart.width>=48 && b.btnStart.height>=48)
    }

    @Test fun `rebound conditional copy row retains incomplete state infinity and current checkbox callback`() {
        val id=Identifier(databaseId=10)
        val original=RuleEvent(id,Identifier(databaseId=1),"原规则",AND)
        val rule=original.copy(name="条件规则",enabledOnStart=false,isRepeatInfinite=true,
            conditions=listOf(TriggerCondition.OnTimerReached(Identifier(databaseId=12),id,"计时",1000,false)))
        val b=ItemScreenEventBinding.inflate(LayoutInflater.from(context))
        b.bind(original.toUiRule(false),true,itemClickedListener={fail("Stale row")})
        var checked:RuleEvent?=null
        b.bind(rule.toUiRule(true),false,selected=true,itemClickedListener={},itemCheckboxClicked={checked=it})
        val summary=b.textExecutionSummary.text.toString()
        assertTrue(summary.contains("计时"))
        assertTrue(summary.contains("1s"))
        assertTrue(summary.contains(context.getString(rule.toUiRule(false).enabledOnStartTextRes)))
        assertTrue(summary.contains(context.getString(R.string.rule_row_trigger_unlimited)))
        assertTrue(summary.contains("配置不完整"))
        assertEquals(View.GONE,b.btnStart.visibility)
        b.checkboxCopy.performClick();assertSame(rule,checked)
        assertFalse(b.checkboxCopy.isChecked)
    }
}
