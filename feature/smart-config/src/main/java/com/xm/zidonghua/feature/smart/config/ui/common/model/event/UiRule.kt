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
package com.xm.zidonghua.feature.smart.config.ui.common.model.event

import androidx.annotation.StringRes
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.R


data class UiRule(
    val event: RuleEvent,
    val name: String,
    val conditionsCountText: String,
    val actionsCountText: String,
    @field:StringRes val enabledOnStartTextRes: Int,
    val haveError: Boolean,
)

fun RuleEvent.toUiRule(inError: Boolean): UiRule {
    @StringRes val enabledOnStartTextRes: Int
    if (enabledOnStart) {
        enabledOnStartTextRes = R.string.item_event_desc_enabled_children
    } else {
        enabledOnStartTextRes = R.string.item_event_desc_disabled_children
    }

    return UiRule(
        event = this,
        name = name,
        conditionsCountText = conditions.size.toString(),
        actionsCountText = actions.size.toString(),
        enabledOnStartTextRes = enabledOnStartTextRes,
        haveError = inError,
    )
}
