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

import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getRunSceneIconRes
import com.xm.zidonghua.core.common.overlays.dialog.implementation.DialogChoice
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getChangeCounterIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getClickIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getIntentIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getNotificationIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getPauseIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getSetTextIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getSwipeIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getSystemActionIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getToggleEventIconRes


/** Choices for the action type selection dialog. */
sealed class ActionTypeChoice(
    title: Int,
    description: Int,
    iconId: Int?,
): DialogChoice(
    title = title,
    description = description,
    iconId = iconId,
    disabledIconId = R.drawable.ic_pro_small,
) {
    data object Touch : ActionTypeChoice(R.string.unified_touch_title, R.string.unified_touch_desc, com.xm.zidonghua.core.ui.R.drawable.ic_recording)
    data object WaitCondition : ActionTypeChoice(R.string.unified_wait_title, R.string.unified_wait_desc, com.xm.zidonghua.core.ui.R.drawable.ic_timer_reached)
    data object ConditionalGroup : ActionTypeChoice(R.string.unified_branch_title, R.string.unified_branch_desc, com.xm.zidonghua.core.ui.R.drawable.ic_condition)
    /** Click Action choice. */
    data object Click : ActionTypeChoice(
        R.string.item_click_title,
        R.string.item_click_desc,
        getClickIconRes(),
    )
    /** Swipe Action choice. */
    data object Swipe : ActionTypeChoice(
        R.string.item_swipe_title,
        R.string.item_swipe_desc,
        getSwipeIconRes(),
    )
    /** Pause Action choice. */
    data object Pause : ActionTypeChoice(
        R.string.config_wait_duration_title,
        R.string.item_pause_desc,
        getPauseIconRes(),
    )
    /** Intent Action choice. */
    data object Intent : ActionTypeChoice(
        R.string.item_intent_title,
        R.string.item_intent_desc,
        getIntentIconRes(),
    )
    /** Toggle Event Action choice. */
    data object ToggleEvent : ActionTypeChoice(
        R.string.item_toggle_event_title,
        R.string.item_toggle_event_desc,
        getToggleEventIconRes(),
    )

    /** Change counter Action choice. */
    data object ChangeCounter : ActionTypeChoice(
        R.string.item_change_counter_title,
        R.string.item_change_counter_desc,
        getChangeCounterIconRes(),
    )

    /** Notification Action choice. */
    data object Notification : ActionTypeChoice(
        R.string.item_notification_title,
        R.string.item_notification_desc,
        getNotificationIconRes(),
    )

    /** Call a saved scene using the shared runtime. */
    data object Scene : ActionTypeChoice(
        R.string.item_run_scene_title,
        R.string.item_run_scene_desc,
        getRunSceneIconRes(),
    )

    /** System Action choice (back, home...). */
    data object System : ActionTypeChoice(
        R.string.item_system_action_title,
        R.string.item_system_action_desc,
        getSystemActionIconRes(),
    )

    /** System Action choice (back, home...). */
    data object SetText : ActionTypeChoice(
        R.string.item_set_text_title,
        R.string.item_set_text_desc,
        getSetTextIconRes(),
    )
}
internal fun standardActionChoices(allowConditionalGroups: Boolean = true): List<ActionTypeChoice> = listOf(ActionTypeChoice.Click, ActionTypeChoice.Swipe,
    ActionTypeChoice.Touch, ActionTypeChoice.WaitCondition, ActionTypeChoice.ConditionalGroup,
    ActionTypeChoice.Pause, ActionTypeChoice.SetText, ActionTypeChoice.System, ActionTypeChoice.Intent,
    ActionTypeChoice.Notification, ActionTypeChoice.ChangeCounter, ActionTypeChoice.ToggleEvent, ActionTypeChoice.Scene).filter { allowConditionalGroups || it != ActionTypeChoice.ConditionalGroup }
