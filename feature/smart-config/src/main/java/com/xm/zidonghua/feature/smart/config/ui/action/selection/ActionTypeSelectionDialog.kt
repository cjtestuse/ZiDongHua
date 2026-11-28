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
package com.xm.zidonghua.feature.smart.config.ui.action.selection

import com.xm.zidonghua.core.common.overlays.dialog.implementation.MultiChoiceDialog
import com.xm.zidonghua.feature.smart.config.R

class ActionTypeSelectionDialog(
    choices: List<ActionTypeChoice>,
    onChoiceSelectedListener: (ActionTypeChoice) -> Unit,
    onCancelledListener: (() -> Unit)? = null,
) : MultiChoiceDialog<ActionTypeChoice>(
    theme = R.style.ScenarioConfigTheme,
    dialogTitleText = R.string.dialog_title_action_type,
    choices = choices,
    onChoiceSelected = onChoiceSelectedListener,
    onCanceled = onCancelledListener,
) {
    override fun choicesForDisplay(): List<ActionTypeChoice> = super.choicesForDisplay().filter {
        it != ActionTypeChoice.Touch || com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)
    }.sortedBy { actionChoiceDisplayOrder.indexOf(it) }

    override fun sectionForChoice(choice: ActionTypeChoice): Int = when (choice) {
        ActionTypeChoice.Click, ActionTypeChoice.Swipe, ActionTypeChoice.SetText, ActionTypeChoice.Touch -> R.string.config_actions_screen
        ActionTypeChoice.Pause, ActionTypeChoice.WaitCondition -> R.string.config_actions_wait
        ActionTypeChoice.Intent, ActionTypeChoice.System, ActionTypeChoice.Notification -> R.string.config_actions_apps
        else -> R.string.config_actions_flow
    }
}

internal val actionChoiceDisplayOrder = listOf(ActionTypeChoice.Click, ActionTypeChoice.Swipe,
    ActionTypeChoice.SetText, ActionTypeChoice.Touch, ActionTypeChoice.Pause, ActionTypeChoice.WaitCondition,
    ActionTypeChoice.Intent, ActionTypeChoice.System, ActionTypeChoice.Notification,
    ActionTypeChoice.ConditionalGroup, ActionTypeChoice.ChangeCounter, ActionTypeChoice.ToggleEvent, ActionTypeChoice.Scene)
