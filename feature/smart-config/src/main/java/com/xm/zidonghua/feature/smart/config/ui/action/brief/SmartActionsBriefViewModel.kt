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

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.core.common.overlays.menu.implementation.brief.ItemBrief
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.feature.smart.config.ui.action.selection.standardActionChoices
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.availability.IsActionCopyAvailableUseCase
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeChoice
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.UiAction
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.toUiAction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

class SmartActionsBriefViewModel @Inject constructor(
    @ApplicationContext context: Context,
    isActionCopyAvailableUseCase: IsActionCopyAvailableUseCase,
    internal val editionRepository: EditionRepository,
    scenarioRepository: IRepository,
) : ViewModel(), ActionConfigurator {

    val actionBriefList: Flow<List<ItemBrief>> = combine(
        editionRepository.editionState.editedEventState.mapNotNull { it.value },
        editionRepository.editionState.editedEventActionsState,
        scenarioRepository.scenarioSummaries.map { scenes -> scenes.associate { it.id to it.name } }.distinctUntilChanged(),
    ) { event, actions, names ->
        actions.value.orEmpty().mapIndexed { index, action ->
            ItemBrief(action.id, action.toUiAction(context, event, inError = !actions.itemValidity[index], sceneNames = names))
        }
    }

    val actionsCanBeSaved: Flow<Boolean> = editionRepository.editionState.editedEventActionsState.map { it.canBeSaved }

    val canCopyActions: Flow<Boolean> = isActionCopyAvailableUseCase()

    val actionTypeChoices: StateFlow<List<ActionTypeChoice>> = editionRepository.editionState.editedEventState
        .map { standardActionChoices(!editionRepository.isInlineEditor) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, standardActionChoices(!editionRepository.isInlineEditor))

    override fun getActionTypeChoices(): List<ActionTypeChoice> =
        actionTypeChoices.value

    override fun createAction(context: Context, choice: ActionTypeChoice): Action = editionRepository.createAction(context, choice)

    override fun startActionEdition(action: Action) {
        editionRepository.startActionEdition(action)
    }

    override fun upsertEditedAction() {
        editionRepository.upsertEditedAction()
    }

    override fun removeEditedAction() {
        editionRepository.deleteEditedAction()
    }

    override fun dismissEditedAction() {
        editionRepository.stopActionEdition()
    }

    fun currentActionCount(): Int = editionRepository.editionState.getEditedEventActions<Action>()?.size ?: 0

    fun clearActions() = editionRepository.clearEventActions()

    fun updateActionOrder(actionsBrief: List<ItemBrief>) =
        editionRepository.updateActionsOrder(actionsBrief.map { brief -> (brief.data as UiAction).action })
}
