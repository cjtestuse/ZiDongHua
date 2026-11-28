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
package com.xm.zidonghua.feature.smart.config.ui.action.brief

import com.xm.zidonghua.feature.smart.config.ui.action.scene.RunSceneDialog
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.feature.smart.config.ui.action.flow.FlowActionDialog
import android.content.Context
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.common.permissions.model.PermissionPostNotification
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
import com.xm.zidonghua.feature.smart.config.ui.action.OnActionConfigCompleteListener
import com.xm.zidonghua.feature.smart.config.ui.action.changecounter.ChangeCounterDialog
import com.xm.zidonghua.feature.smart.config.ui.action.click.ClickDialog
import com.xm.zidonghua.feature.smart.config.ui.action.intent.IntentDialog
import com.xm.zidonghua.feature.smart.config.ui.action.notification.NotificationDialog
import com.xm.zidonghua.feature.smart.config.ui.action.pause.PauseDialog
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeChoice
import com.xm.zidonghua.feature.smart.config.ui.action.settext.SetTextDialog
import com.xm.zidonghua.feature.smart.config.ui.action.swipe.SwipeDialog
import com.xm.zidonghua.feature.smart.config.ui.action.system.SystemActionDialog
import com.xm.zidonghua.feature.smart.config.ui.action.toggleevent.ToggleEventDialog
import com.xm.zidonghua.feature.smart.config.ui.common.starters.newNotificationPermissionStarterOverlay
import com.xm.zidonghua.feature.smart.config.ui.copy.action.ActionCopyDialog


internal interface ActionConfigurator {
    fun getActionTypeChoices(): List<ActionTypeChoice>
    fun createAction(context: Context, choice: ActionTypeChoice): Action
    fun startActionEdition(action: Action)
    fun upsertEditedAction()
    fun removeEditedAction()
    fun dismissEditedAction()
}

internal fun BaseOverlay.showActionCopyDialog(configurator: ActionConfigurator) {
    overlayManager.navigateTo(
        context = context,
        newOverlay = ActionCopyDialog(
            onActionsCopied = { newCopyActions ->
                if (newCopyActions.size == 1)
                    showActionConfigDialog(configurator, newCopyActions[0])
            }
        ),
    )
}

internal fun BaseOverlay.showActionConfigDialog(configurator: ActionConfigurator, action: Action) {
    configurator.startActionEdition(action)

    val actionConfigDialogListener: OnActionConfigCompleteListener by lazy {
        object : OnActionConfigCompleteListener {
            override fun onConfirmClicked() { configurator.upsertEditedAction() }
            override fun onDeleteClicked() { configurator.removeEditedAction() }
            override fun onDismissClicked() { configurator.dismissEditedAction() }
        }
    }

    val overlay = when (action) {
        is Touch, is WaitCondition, is ConditionalActionGroup -> FlowActionDialog(actionConfigDialogListener)
        is Click -> ClickDialog(actionConfigDialogListener)
        is Swipe -> SwipeDialog(actionConfigDialogListener)
        is Pause -> PauseDialog(actionConfigDialogListener)
        is Intent -> IntentDialog(actionConfigDialogListener)
        is SystemAction -> SystemActionDialog(actionConfigDialogListener)
        is ToggleEvent -> ToggleEventDialog(actionConfigDialogListener)
        is ChangeCounter -> ChangeCounterDialog(actionConfigDialogListener)
        is RunScene -> RunSceneDialog(actionConfigDialogListener)
        is SetText -> SetTextDialog(actionConfigDialogListener)
        is Notification -> {
            if (PermissionPostNotification().checkIfGranted(context)) NotificationDialog(actionConfigDialogListener)
            else newNotificationPermissionStarterOverlay(context)
        }
    }


    overlayManager.navigateTo(
        context = context,
        newOverlay = overlay,
        hideCurrent = true,
    )
}
