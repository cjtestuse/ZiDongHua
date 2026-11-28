/*
 * Copyright (C) 2026 Kevin Buzeau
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
package com.xm.zidonghua.feature.smart.config.ui.action.scene

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository

import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.take

import javax.inject.Inject

data class AvailableScene(
    val id: Identifier,
    val name: String,
)

class RunSceneViewModel @Inject constructor(
    private val editionRepository: EditionRepository,
    scenarioRepository: IRepository,
) : ViewModel() {

    private val configuredRunScene = editionRepository.editionState.editedActionState
        .mapNotNull { action -> action.value }
        .filterIsInstance<RunScene>()

    private val editedActionHasChanged: StateFlow<Boolean> =
        editionRepository.editionState.editedActionState
            .map { it.hasChanged }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val availableScenes: StateFlow<List<AvailableScene>> = combine(
        scenarioRepository.scenarioSummaries, editionRepository.editionState.scenarioState,
    ) { scenarios, owner ->
        scenarios.asSequence().filter { it.eventCount > 0 && it.id != owner.value?.id }
            .map { AvailableScene(it.id, it.name) }.sortedBy { it.name.lowercase() }.toList()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(FlowPreview::class)
    val isEditingAction: Flow<Boolean> = editionRepository.isEditingAction
        .distinctUntilChanged()
        .debounce(1000)

    val name: Flow<String?> = configuredRunScene
        .map { it.name }
        .take(1)
    val nameError: Flow<Boolean> = configuredRunScene.map { it.name.isNullOrBlank() }

    val targetScenarioName: Flow<String?> = configuredRunScene
        .combine(scenarioRepository.scenarioSummaries) { action, scenes ->
            scenes.firstOrNull { it.id == action.targetScenarioId }?.name ?: action.targetScenarioName
        }

    val isSceneSelectorEnabled: Flow<Boolean> = availableScenes
        .map { it.isNotEmpty() }

    val isSelectedSceneAvailable: Flow<Boolean> = combine(
        configuredRunScene,
        availableScenes,
    ) { runScene, scenarios ->
        val selectedScenarioId = runScene.targetScenarioId ?: return@combine false
        scenarios.any { scenario -> scenario.id == selectedScenarioId }
    }

    val isValidAction: Flow<Boolean> = combine(
        editionRepository.editionState.editedActionState,
        isSelectedSceneAvailable,
    ) { editedActionState, isSelectedSceneAvailable ->
        editedActionState.canBeSaved && isSelectedSceneAvailable
    }

    fun hasUnsavedModifications(): Boolean =
        editedActionHasChanged.value

    fun getAvailableScenes(): List<AvailableScene> =
        availableScenes.value

    fun setName(name: String) {
        editionRepository.editionState.getEditedAction<RunScene>()?.let { runScene ->
            editionRepository.updateEditedAction(runScene.copy(name = "" + name))
        }
    }

    fun setScene(scenario: AvailableScene) {
        editionRepository.editionState.getEditedAction<RunScene>()?.let { runScene ->
            editionRepository.updateEditedAction(
                runScene.copy(
                    targetScenarioId = scenario.id,
                    targetScenarioName = scenario.name,
                )
            )
        }
    }
}
