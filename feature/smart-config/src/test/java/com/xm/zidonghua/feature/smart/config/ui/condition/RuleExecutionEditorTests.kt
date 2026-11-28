package com.xm.zidonghua.feature.smart.config.ui.condition

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeRuleExecutionBinding
import com.xm.zidonghua.feature.smart.config.ui.event.*
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class RuleExecutionEditorTests {
    private val app = ApplicationProvider.getApplicationContext<Application>().apply { setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme) }
    private fun id(n: Long) = Identifier(databaseId = n)
    private val signal = TriggerCondition.OnBroadcastReceived(id(4), id(2), "目标出现", "fixture.VISIBLE")
    private val rule = RuleEvent(id(2), id(1), "寻找图标", AND, listOf(Pause(id(3), id(2), "等待", 0, 100)))
    private class Fixture(val app: Application, val state: ExecutionFormState = ExecutionFormState()) {
        val binding = IncludeRuleExecutionBinding.inflate(LayoutInflater.from(app))
        val interval = LinearLayout(app)
        var repetition = ActionGroupRepetition()
        var conditionResult: ((ConditionSet) -> Unit)? = null
        var changes = 0
        val editor = RuleExecutionEditor(binding, interval, state,
            { _, changed -> conditionResult = changed; TextView(app) },
            { repetition = it; changes++ }, {})
        fun select(mode: ActionGroupRepeatMode) = binding.groupExecutionMode.onItemClickListener!!.onItemClick(null, null, mode.ordinal, 0)
    }

    @Test fun `once count and until show only applicable controls and rendering does not mutate draft`() {
        val f = Fixture(app)
        f.editor.render(f.repetition, 2)
        assertEquals(0, f.changes)
        assertEquals(View.GONE, f.binding.groupCountLayout.visibility)
        assertEquals(View.GONE, f.binding.groupEndConditions.visibility)
        assertEquals(View.GONE, f.binding.groupExecutionScope.visibility)
        assertEquals(View.GONE, f.binding.groupExecutionHint.visibility)
        f.select(ActionGroupRepeatMode.COUNT)
        f.binding.groupCount.setText("3")
        assertEquals(3, f.repetition.count)
        assertTrue(f.repetition.isComplete())
        assertEquals(View.VISIBLE, f.binding.groupCountLayout.visibility)
        assertEquals(View.VISIBLE, f.binding.groupExecutionScope.visibility)
        f.select(ActionGroupRepeatMode.UNTIL)
        assertEquals(View.GONE, f.binding.groupCountLayout.visibility)
        assertEquals(View.VISIBLE, f.binding.groupEndConditions.visibility)
        assertFalse(f.repetition.isComplete())
        f.conditionResult!!.invoke(ConditionSet(listOf(signal)))
        assertTrue(f.repetition.isComplete())
        assertEquals(listOf(signal), f.repetition.endConditions.conditions)
        f.select(ActionGroupRepeatMode.ONCE)
        assertEquals(View.GONE, f.binding.groupEndConditions.visibility)
        assertEquals(View.GONE, f.interval.visibility)
        assertEquals(listOf(signal), f.repetition.endConditions.conditions)
    }

    @Test fun `blank round count stays invalid and survives a recreated view without becoming zero text`() {
        val f = Fixture(app)
        f.editor.render(f.repetition, 1); f.select(ActionGroupRepeatMode.COUNT)
        f.binding.groupCount.setText("")
        assertFalse(f.repetition.isComplete())
        assertNotNull(f.binding.groupCountLayout.error)
        val recreated = Fixture(app, f.state)
        recreated.editor.render(f.repetition, 1)
        assertEquals("", recreated.binding.groupCount.text.toString())
        assertEquals(0, recreated.changes)
        recreated.binding.groupCount.setText("99999")
        assertTrue(recreated.repetition.isComplete())
        recreated.binding.groupCount.setText("100000")
        assertFalse(recreated.repetition.isComplete())
    }

    @Test fun `summaries keep rule trigger limits separate from execution rounds and condition outcomes`() {
        val counted = rule.copy(repeatCount = 1, actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.COUNT, count = 3))
        assertTrue(counted.groupExecutionSummary(app).contains("3 轮"))
        assertTrue(counted.triggerLimitSummary(app).contains("触发 1 次"))
        assertTrue(counted.executionPreview(app).contains("共执行 3 轮"))
        val until = rule.copy(actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.UNTIL, endConditions = ConditionSet(listOf(signal))))
        assertTrue(until.groupExecutionSummary(app).contains("目标出现"))
        assertTrue(until.executionPreview(app).contains("先检查"))
        assertTrue(until.executionPreview(app).contains("继续检查后续规则"))
        val any = until.copy(actionGroupRepetition = until.actionGroupRepetition.copy(endConditions = ConditionSet(listOf(signal, signal.copy(id = id(5))), OR)))
        assertTrue(any.endConditionsSummary(app).contains("任意"))
        assertTrue(any.endConditionsSummary(app).contains("2"))
        assertTrue(until.copy(enabledOnStart = false).executionPreview(app).contains("先由其他动作启用"))
    }

    @Test fun `unfinished end conditions do not claim the group will execute once and unused invalid interval cannot trap a mode switch`() {
        val f = Fixture(app)
        val invalid = ActionGroupRepetition(ActionGroupRepeatMode.UNTIL, checkIntervalMs = -1)
        f.editor.render(invalid, 2)
        assertFalse(invalid.isComplete())
        assertTrue(rule.copy(actionGroupRepetition = invalid).groupExecutionSummary(app).contains("请配置结束条件"))
        assertTrue(rule.copy(actionGroupRepetition = invalid).executionPreview(app).contains("才能保存"))
        f.select(ActionGroupRepeatMode.ONCE)
        assertTrue(f.repetition.isComplete())
        assertEquals(ActionGroupRepeatMode.ONCE, f.repetition.mode)
    }
}
