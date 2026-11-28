package com.xm.zidonghua.feature.smart.config.ui.event

import com.xm.zidonghua.core.ui.validation.validationError

import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.textview.MaterialTextView
import com.xm.zidonghua.core.domain.model.action.MAX_REPEAT_COUNT
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode
import com.xm.zidonghua.core.domain.model.event.ActionGroupRepetition
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeRuleExecutionBinding
import com.xm.zidonghua.feature.smart.config.ui.common.DurationFieldState
import com.xm.zidonghua.feature.smart.config.ui.common.durationField
import com.xm.zidonghua.core.ui.bindings.dropdown.DropdownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems

/** Keep raw input across nested editors and view recreation, without changing the execution protocol. */
internal class ExecutionFormState {
    var countText: String? = null
    var interval: DurationFieldState? = null
}

/** Inline rule form. Nested pages are needed only for editing an individual condition. */
internal class RuleExecutionEditor(
    private val binding: IncludeRuleExecutionBinding,
    private val intervalContainer: LinearLayout,
    private val state: ExecutionFormState,
    private val conditionView: (ConditionSet, (ConditionSet) -> Unit) -> View,
    private val changed: (ActionGroupRepetition) -> Unit,
    focus: (EditText) -> Unit,
) {
    private val context = binding.root.context
    private var value: ActionGroupRepetition? = null
    private var updating = false
    private var actions = 0
    private val focusField = focus

    init {
        binding.groupExecutionMode.apply {
            val modes = listOf(R.string.ux_once, R.string.ux_count, R.string.ux_until).map(::DropdownItem)
            setItems(modes, { selected ->
                val current = value ?: return@setItems
                val next = current.copy(mode = ActionGroupRepeatMode.entries[modes.indexOf(selected)])
                // A hidden, incomplete interval must not block a mode that never uses it.
                if (next.mode != ActionGroupRepeatMode.UNTIL && next.checkIntervalMs !in 50L..60_000L) {
                    state.interval = null
                    commit(next.copy(checkIntervalMs = ActionGroupRepetition().checkIntervalMs))
                } else commit(next)
            })
        }
        binding.groupCount.doAfterTextChanged {
            if (!updating && value != null) {
                state.countText = it?.toString().orEmpty()
                commit(checkNotNull(value).copy(count = state.countText!!.toIntOrNull() ?: 0))
            }
        }
        focus(binding.groupCount)
    }

    fun render(repetition: ActionGroupRepetition, actionCount: Int) {
        val previous = value
        value = repetition; actions = actionCount
        updating = true
        if (previous?.mode != repetition.mode) binding.groupExecutionMode.setText(context.getString(when (repetition.mode) {
            ActionGroupRepeatMode.ONCE -> R.string.ux_once
            ActionGroupRepeatMode.COUNT -> R.string.ux_count
            ActionGroupRepeatMode.UNTIL -> R.string.ux_until
        }), false)
        val retained = state.countText?.takeIf { (it.toIntOrNull() ?: 0) == repetition.count }
        val count = retained ?: repetition.count.toString()
        if (binding.groupCount.text.toString() != count) binding.groupCount.setText(count)
        updating = false
        binding.groupCountLayout.visibility = if (repetition.mode == ActionGroupRepeatMode.COUNT) View.VISIBLE else View.GONE
        binding.groupCountLayout.validationError = if (repetition.mode == ActionGroupRepeatMode.COUNT && repetition.count !in 1..MAX_REPEAT_COUNT)
            context.getString(R.string.config_integer_range, "1", MAX_REPEAT_COUNT.toString()) else null
        binding.groupExecutionScope.text = context.getString(R.string.ux_execution_scope, actionCount)
        binding.groupExecutionHint.setText(if (repetition.mode == ActionGroupRepeatMode.UNTIL) R.string.ux_until_precheck else R.string.ux_group_finished)
        binding.groupExecutionScope.visibility = if (repetition.mode == ActionGroupRepeatMode.ONCE) View.GONE else View.VISIBLE
        binding.groupExecutionHint.visibility = if (repetition.mode == ActionGroupRepeatMode.ONCE) View.GONE else View.VISIBLE
        binding.groupEndConditions.visibility = if (repetition.mode == ActionGroupRepeatMode.UNTIL) View.VISIBLE else View.GONE
        if (repetition.mode == ActionGroupRepeatMode.UNTIL && (binding.groupEndConditions.childCount == 0 || previous?.endConditions != repetition.endConditions)) {
            binding.groupEndConditions.removeAllViews()
            binding.groupEndConditions.addView(conditionView(repetition.endConditions) { commit(checkNotNull(value).copy(endConditions = it)) })
        }
        intervalContainer.visibility = if (repetition.mode == ActionGroupRepeatMode.UNTIL) View.VISIBLE else View.GONE
        if (intervalContainer.childCount == 0 || previous?.checkIntervalMs != repetition.checkIntervalMs && state.interval?.value() != repetition.checkIntervalMs) {
            intervalContainer.removeAllViews()
            val interval = state.interval?.takeIf { it.value() == repetition.checkIntervalMs } ?: DurationFieldState(repetition.checkIntervalMs)
            state.interval = interval
            intervalContainer.addView(durationField(context, R.string.ux_between_checks, interval, 50L..60_000L,
                { commit(checkNotNull(value).copy(checkIntervalMs = it)) }, focusField))
            intervalContainer.addView(MaterialTextView(context).apply {
                setText(R.string.ux_between_checks_hint); setTextAppearance(R.style.AppTheme_Type_BodySmall)
            })
        }
    }

    private fun commit(next: ActionGroupRepetition) {
        render(next, actions)
        changed(next)
    }
}
