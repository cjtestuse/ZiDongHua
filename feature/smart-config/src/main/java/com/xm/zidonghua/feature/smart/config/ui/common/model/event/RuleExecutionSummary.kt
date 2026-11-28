package com.xm.zidonghua.feature.smart.config.ui.common.model.event

import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.brief
import android.content.Context
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.R

internal fun RuleEvent.endConditionsSummary(context: Context): String {
    val set = actionGroupRepetition.endConditions
    return if (set.conditions.isEmpty()) context.getString(R.string.ux_missing_end_summary) else set.brief(context)
}

internal fun RuleEvent.groupExecutionSummary(context: Context): String = when (actionGroupRepetition.mode) {
    ActionGroupRepeatMode.ONCE -> context.getString(R.string.ux_mode_once_summary)
    ActionGroupRepeatMode.COUNT -> context.getString(R.string.ux_mode_count_summary, actionGroupRepetition.count)
    ActionGroupRepeatMode.UNTIL -> if (actionGroupRepetition.endConditions.conditions.isEmpty()) context.getString(R.string.ux_until_required)
        else context.getString(R.string.ux_mode_until_summary, endConditionsSummary(context))
}

internal fun RuleEvent.triggerLimitSummary(context: Context): String = context.getString(
    if (isRepeatInfinite) R.string.ux_trigger_unlimited else R.string.ux_trigger_limit, repeatCount)

internal fun RuleEvent.executionPreview(context: Context): String {
    val start = context.getString(if (conditions.isEmpty()) R.string.ux_preview_start_direct else R.string.ux_preview_start_conditional)
    val body = when (actionGroupRepetition.mode) {
        ActionGroupRepeatMode.ONCE -> context.getString(R.string.ux_preview_once, start, actions.size)
        ActionGroupRepeatMode.COUNT -> context.getString(R.string.ux_preview_count, start, actions.size, actionGroupRepetition.count)
        ActionGroupRepeatMode.UNTIL -> if (actionGroupRepetition.endConditions.conditions.isEmpty()) context.getString(R.string.ux_preview_until_required)
            else context.getString(R.string.ux_preview_until, start, actions.size, endConditionsSummary(context))
    }
    return (if (enabledOnStart) "" else context.getString(R.string.ux_preview_disabled)) + body
}
