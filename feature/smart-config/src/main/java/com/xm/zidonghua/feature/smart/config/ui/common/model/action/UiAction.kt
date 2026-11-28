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

import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.common.optionsSummary
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.brief
import com.xm.zidonghua.core.ui.utils.formatDuration
import android.content.Context
import androidx.annotation.DrawableRes
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.ChangeCounter
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.Intent
import com.xm.zidonghua.core.domain.model.action.Notification
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.action.SetText
import com.xm.zidonghua.core.domain.model.action.Swipe
import com.xm.zidonghua.core.domain.model.action.SystemAction
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.event.RuleEvent


data class UiAction(
    @param:DrawableRes val icon: Int,
    val name: String,
    val description: String,
    val action: Action,
    val haveError: Boolean,
)

internal fun Action.toUiAction(context: Context, parent: RuleEvent? = null, inError: Boolean = !isComplete(),
    sceneNames: Map<com.xm.zidonghua.core.base.identifier.Identifier, String> = emptyMap()): UiAction =
    UiAction(
        action = this,
        name = name!!,
        icon = getIconRes(),
        description = getActionDescription(context, parent, inError, sceneNames),
        haveError = inError,
    )

@DrawableRes
internal fun Action.getIconRes(): Int = when (this) {
    is Touch -> com.xm.zidonghua.core.ui.R.drawable.ic_recording
    is WaitCondition -> com.xm.zidonghua.core.ui.R.drawable.ic_timer_reached
    is ConditionalActionGroup -> com.xm.zidonghua.core.ui.R.drawable.ic_condition
    is Click -> getClickIconRes()
    is Swipe -> getSwipeIconRes()
    is Pause -> getPauseIconRes()
    is Intent -> getIntentIconRes()
    is ToggleEvent -> getToggleEventIconRes()
    is ChangeCounter -> getChangeCounterIconRes()
    is Notification -> getNotificationIconRes()
    is SystemAction -> getSystemActionIconRes()
    is SetText -> getSetTextIconRes()
    is RunScene -> getRunSceneIconRes()
}

internal fun Action.getActionDescription(context: Context, parent: RuleEvent?, inError: Boolean,
    sceneNames: Map<com.xm.zidonghua.core.base.identifier.Identifier, String> = emptyMap()): String = when (this) {
    is Touch -> if (inError || gesture == null) context.getString(R.string.item_error_action_invalid_generic)
        else context.getString(R.string.unified_touch_details, gesture!!.maxPointers, gesture!!.strokes.size, gesture!!.durationMs) + " · " + optionsSummary(context)
    is WaitCondition -> if (inError) context.getString(R.string.item_error_action_invalid_generic)
        else listOf(conditionSet.brief(context),
            context.getString(R.string.config_wait_limit) + " " + formatDuration(timeoutMs),
            context.getString(if (onTimeout == WaitTimeoutBehavior.STOP) R.string.unified_timeout_stop else R.string.unified_timeout_continue)).joinToString(" · ")
    is ConditionalActionGroup -> if (inError) context.getString(R.string.item_error_action_invalid_generic)
        else conditionSet.brief(context) + " · " + context.getString(R.string.ux_branch_summary, conditionSet.conditions.size, thenActions.size, elseActions.size)
    is Click -> getDescription(context, parent, inError)
    is Swipe -> getDescription(context, inError)
    is Pause -> getDescription(context, inError)
    is Intent -> getDescription(context, inError)
    is ToggleEvent -> getDescription(context, inError)
    is ChangeCounter -> getDescription(context, inError)
    is Notification -> getDescription(context, inError)
    is SystemAction -> getDescription(context, inError)
    is SetText -> getDescription(context, inError)
    is RunScene -> getDescription(context, inError, sceneNames)
}
