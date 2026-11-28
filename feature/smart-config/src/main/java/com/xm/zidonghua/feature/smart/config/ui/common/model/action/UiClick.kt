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
package com.xm.zidonghua.feature.smart.config.ui.common.model.action

import com.xm.zidonghua.feature.smart.config.ui.common.optionsSummary
import android.content.Context
import androidx.annotation.DrawableRes
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.ui.utils.formatDuration
import com.xm.zidonghua.feature.smart.config.R


@DrawableRes
internal fun getClickIconRes(): Int =
    R.drawable.ic_click

internal fun Click.getDescription(context: Context, parent: RuleEvent?, inError: Boolean): String {
    if (inError || !isComplete()) return context.getString(R.string.item_error_action_invalid_generic)
    val target = if (positionType == Click.PositionType.ON_DETECTED_CONDITION) {
        val condition = parent?.conditions?.find { it.id == clickOnConditionId }
        context.getString(if (condition != null) R.string.item_click_details_on_condition else R.string.item_click_details_on_condition_unknown,
            formatDuration(pressDuration ?: 1), condition?.name.orEmpty())
    } else "(${position!!.x}, ${position!!.y}) · " + context.getString(R.string.item_click_details_at_position, formatDuration(pressDuration ?: 1))
    val mode = com.xm.zidonghua.core.ui.model.ClickMode.infer(com.xm.zidonghua.core.ui.model.ClickModeValues(
        pressDuration ?: 1, repeatCount, isRepeatInfinite, repeatDelayMs)).name(context)
    return listOf(mode, target, optionsSummary(context)).joinToString(" · ")
}
