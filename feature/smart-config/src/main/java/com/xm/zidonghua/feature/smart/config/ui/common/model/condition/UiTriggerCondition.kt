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
package com.xm.zidonghua.feature.smart.config.ui.common.model.condition

import android.content.Context
import com.xm.zidonghua.core.domain.model.schedule.CronSchedule
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.describeTimerSchedule
import androidx.annotation.DrawableRes

import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.ComparisonOperation.*
import com.xm.zidonghua.core.ui.utils.formatDuration
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.toNaturalDisplayString
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.localizedBroadcastActionName


data class UiTriggerCondition(
    override val condition: TriggerCondition,
    override val name: String,
    override val haveError: Boolean,
    @field:DrawableRes override val iconRes: Int,
    val description: String,
) : UiCondition()

internal fun TriggerCondition.toUiTriggerCondition(context: Context, inError: Boolean) = UiTriggerCondition(
    condition = this,
    name = name,
    iconRes = getIconRes(),
    description = getTriggerConditionDescription(context),
    haveError = inError,
)

private fun TriggerCondition.getTriggerConditionDescription(context: Context): String =
    when (this) {
        is TriggerCondition.OnBroadcastReceived -> context.getString(
            R.string.item_broadcast_received_details,
            intentAction.localizedBroadcastActionName(context),
        )

        is TriggerCondition.OnCounterCountReached -> context.getString(
            R.string.item_counter_reached_details,
            counterName,
            getComparisonOperationDisplayName(context),
            counterValue.toNaturalDisplayString(),
        )

        is TriggerCondition.OnTimerReached -> if (isScheduled) cronExpression?.let(CronSchedule::parseOrNull)
            ?.let { context.describeTimerSchedule(it) } ?: context.getString(R.string.timer_schedule_error_syntax)
        else context.getString(R.string.item_timer_reached_details, formatDuration(durationMs))
    }

private fun TriggerCondition.OnCounterCountReached.getComparisonOperationDisplayName(context: Context): String =
    when (comparisonOperation) {
        GREATER -> context.getString(R.string.comparison_operator_greater)
        GREATER_OR_EQUALS -> context.getString(R.string.comparison_operator_greater_or_equals)
        EQUALS -> context.getString(R.string.comparison_operator_equals)
        LOWER_OR_EQUALS -> context.getString(R.string.comparison_operator_lower_or_equals)
        LOWER -> context.getString(R.string.comparison_operator_lower)
    }
