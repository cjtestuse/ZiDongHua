package com.xm.zidonghua.feature.smart.config.ui.action.brief

import android.content.Context
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeChoice

internal fun EditionRepository.createAction(context: Context, choice: ActionTypeChoice): Action = when (choice) {
        ActionTypeChoice.Touch -> editedItemsBuilder.createNewTouch(context)
        ActionTypeChoice.WaitCondition -> editedItemsBuilder.createNewWaitCondition(context)
        ActionTypeChoice.ConditionalGroup -> editedItemsBuilder.createNewConditionalGroup(context)
        ActionTypeChoice.Click -> editedItemsBuilder.createNewClick(context)
        ActionTypeChoice.Swipe -> editedItemsBuilder.createNewSwipe(context)
        ActionTypeChoice.Pause -> editedItemsBuilder.createNewPause(context)
        ActionTypeChoice.Intent -> editedItemsBuilder.createNewIntent(context)
        ActionTypeChoice.ToggleEvent -> editedItemsBuilder.createNewToggleEvent(context)
        ActionTypeChoice.ChangeCounter -> editedItemsBuilder.createNewChangeCounter(context)
        ActionTypeChoice.Notification -> editedItemsBuilder.createNewNotification(context)
        ActionTypeChoice.System -> editedItemsBuilder.createNewSystemAction(context)
        ActionTypeChoice.SetText -> editedItemsBuilder.createNewSetText(context)
        ActionTypeChoice.Scene -> editedItemsBuilder.createNewRunScene(context)
    }
