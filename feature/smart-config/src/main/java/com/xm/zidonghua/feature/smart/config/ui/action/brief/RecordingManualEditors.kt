package com.xm.zidonghua.feature.smart.config.ui.action.brief

import android.content.Context
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.recording.RecordingDraft
import com.xm.zidonghua.feature.smart.config.ui.action.selection.*
import com.xm.zidonghua.feature.smart.config.ui.event.EventDialog
import com.xm.zidonghua.feature.smart.config.ui.recording.RecordingEntryPoint
import dagger.hilt.EntryPoints

/** Pause-time insertion uses precisely the same editors as non-recorded configuration. */
fun BaseOverlay.showManualRecordingItem(draft: RecordingDraft) {
    val edition = EntryPoints.get(context.applicationContext, RecordingEntryPoint::class.java).editionRepository()
    if (draft.isRules) {
        val event = edition.editedItemsBuilder.createNewRule(context)
        edition.startEventEdition(event)
        overlayManager.navigateTo(context, EventDialog(
            onConfigComplete = {
                val saved = edition.editionState.getEditedEvent()
                edition.upsertEditedEvent()
                if (saved != null) {
                    val index = draft.gap.index()
                    val rules = edition.editionState.getAllEditedEvents().filterNot { it.id == saved.id }.toMutableList()
                    rules.add(index.coerceIn(0, rules.size), saved)
                    edition.updateRulesOrder(rules)
                }
                edition.stopEventEdition()
            },
            onDelete = { edition.deleteEditedEvent(); edition.stopEventEdition() },
            onDismiss = edition::stopEventEdition), hideCurrent = true)
    } else {
        val configurator = object : ActionConfigurator {
            override fun getActionTypeChoices() = standardActionChoices(!edition.isInlineEditor)
            override fun createAction(context: Context, choice: ActionTypeChoice) = edition.createAction(context, choice)
            override fun startActionEdition(action: Action) { edition.startActionEdition(action) }
            override fun upsertEditedAction() {
                val saved = edition.editionState.getEditedAction<Action>()
                edition.upsertEditedAction()
                if (saved != null) {
                    val index = draft.gap.index()
                    val actions = edition.editionState.getEditedEventActions<Action>().orEmpty().filterNot { it.id == saved.id }.toMutableList()
                    actions.add(index.coerceIn(0, actions.size), saved)
                    edition.updateActionsOrder(actions)
                }
                edition.stopActionEdition()
            }
            override fun removeEditedAction() { edition.deleteEditedAction(); edition.stopActionEdition() }
            override fun dismissEditedAction() { edition.stopActionEdition() }
        }
        overlayManager.navigateTo(context, ActionTypeSelectionDialog(choices = configurator.getActionTypeChoices(), onChoiceSelectedListener = { choice ->
            showActionConfigDialog(configurator, configurator.createAction(context, choice))
        }), hideCurrent = true)
    }
}
