/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.feature.smart.config.ui.common.bindings

import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.brief
import android.view.View
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.groupExecutionSummary
import com.xm.zidonghua.core.base.extensions.getThemeColor
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.ItemScreenEventBinding
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.UiRule

/**
 * Bind the [ItemScreenEventBinding] to an event.
 *
 * @param item the event represented by this view binding.
 * @param startBtnVisible true to show the start button, false to hide it.
 * @param itemClickedListener called when the user clicks on the item.
 */
fun ItemScreenEventBinding.bind(
    item: UiRule,
    startBtnVisible: Boolean,
    copyValidity: Boolean? = null,
    selected: Boolean? = null,
    itemClickedListener: (RuleEvent) -> Unit,
    itemCheckboxClicked: ((RuleEvent) -> Unit)? = null,
) {
    textName.text = item.name
    val context = root.context
    val definition = listOfNotNull(
        context.getString(item.enabledOnStartTextRes).takeUnless { item.event.enabledOnStart },
        if (item.event.conditions.isEmpty()) context.getString(R.string.ux_direct_start)
            else ConditionSet(item.event.conditions, item.event.conditionOperator).brief(context),
        context.getString(R.string.rule_row_actions, item.actionsCountText),
    ).joinToString(" · ")
    val execution = listOf(
        item.event.groupExecutionSummary(context),
        if (item.event.isRepeatInfinite) context.getString(R.string.rule_row_trigger_unlimited)
            else context.getString(R.string.rule_row_trigger_limit, item.event.repeatCount),
    ).joinToString(" · ")
    val metadata = if (context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
        val event = item.event
        val compactExecution = when (event.actionGroupRepetition.mode) {
            com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode.ONCE -> context.getString(R.string.compact_rule_once)
            com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode.COUNT -> context.getString(R.string.compact_rule_count, event.actionGroupRepetition.count)
            com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode.UNTIL -> event.groupExecutionSummary(context)
        }
        listOfNotNull(
            context.getString(item.enabledOnStartTextRes).takeUnless { event.enabledOnStart },
            when (event.conditions.size) {
                0 -> context.getString(R.string.ux_direct_start)
                1 -> ConditionSet(event.conditions, event.conditionOperator).brief(context)
                else -> context.getString(if (event.conditionOperator == com.xm.zidonghua.core.domain.model.AND)
                    R.string.compact_rule_all_conditions else R.string.compact_rule_any_conditions, event.conditions.size)
            },
            context.getString(R.string.compact_rule_actions, item.actionsCountText),
            compactExecution,
            if (event.isRepeatInfinite) context.getString(R.string.compact_rule_trigger_unlimited)
                else context.getString(R.string.compact_rule_trigger_limit, event.repeatCount),
        ).joinToString(" · ")
    } else "$definition\n$execution"
    textExecutionSummary.text = if (item.haveError) context.getString(R.string.rule_row_incomplete, metadata) else metadata
    textExecutionSummary.contentDescription = "$definition\n$execution"
    textExecutionSummary.setTextColor(context.getThemeColor(if (item.haveError) R.attr.colorError else R.attr.colorOnSurfaceVariant))

    btnStart.visibility = if (startBtnVisible) View.VISIBLE else View.GONE

    checkboxCopy.visibility = if (selected != null) View.VISIBLE else View.GONE
    checkboxCopy.isChecked = selected == true
    checkboxCopy.setOnClickListener { itemCheckboxClicked?.invoke(item.event) }
    root.setOnClickListener { itemClickedListener(item.event) }

    if (copyValidity != null) {
        copyValidityIcon.visibility = View.VISIBLE
        copyValidityIcon.setImageResource(
            if (copyValidity) R.drawable.ic_confirm
            else R.drawable.ic_cancel
        )
    } else {
        copyValidityIcon.visibility = View.GONE
    }
}
