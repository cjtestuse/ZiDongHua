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
package com.xm.zidonghua.scenarios.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.scenarios.groups.ScenarioGroupFilter
import com.xm.zidonghua.scenarios.groups.ScenarioGroupSaveResult
import com.xm.zidonghua.scenarios.groups.ScenarioGroupSummary
import com.xm.zidonghua.scenarios.groups.ScenarioGroupTarget
import com.xm.zidonghua.scenarios.groups.ScenarioGroupUiState
import com.xm.zidonghua.scenarios.groups.ScenarioGroupingRepository
import com.xm.zidonghua.scenarios.list.sort.ScenarioSortConfig
import com.xm.zidonghua.scenarios.list.sort.ScenarioSortConfigRepository

import dagger.hilt.android.lifecycle.HiltViewModel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

import javax.inject.Inject

@HiltViewModel
class ScenarioListViewModel @Inject constructor(
    private val filteredScenarioListUseCase: FilteredScenarioListUseCase,
    private val sortConfigRepository: ScenarioSortConfigRepository,
    private val groupingRepository: ScenarioGroupingRepository,
    private val smartRepository: IRepository,
) : ViewModel() {

    suspend fun runResultRules(sceneId: Long) = smartRepository.getRules(sceneId)

    private val isSearchActive = MutableStateFlow(false)
    private val searchQuery = MutableStateFlow("")

    /** Input changes synchronously; the list's combined state may still describe earlier input. */
    internal val currentSearchInput: ScenarioSearchInput
        get() = ScenarioSearchInput(isSearchActive.value, searchQuery.value)

    private val hasAnyScenarios = filteredScenarioListUseCase.hasAnyScenarios
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    private val isLoaded = filteredScenarioListUseCase.isLoaded
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    private val orderedItems = filteredScenarioListUseCase.orderedItems
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val selectedGroupHasScenarios = filteredScenarioListUseCase.selectedGroupHasScenarios
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    private val groupSummary = filteredScenarioListUseCase.groupSummary
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ScenarioGroupSummary(
                groups = emptyList(),
                selectedFilter = ScenarioGroupFilter.All,
                hasUngroupedScenarios = false,
            ),
        )

    val sortConfig: StateFlow<ScenarioSortConfig> =
        sortConfigRepository.getSortConfig().stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ScenarioSortConfig.DEFAULT,
        )

    val groupUiState: StateFlow<ScenarioGroupUiState> = combine(
        groupSummary,
        hasAnyScenarios,
    ) { summary, hasAnyScenario ->
        ScenarioGroupUiState(
            visible = true,
            groups = summary.groups,
            selectedFilter = summary.selectedFilter,
            hasUngroupedScenarios = summary.hasUngroupedScenarios,
        )
    }
        .distinctUntilChanged()
        .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ScenarioGroupUiState(visible = true),
    )

    private val listDisplayContentState = combine(
        orderedItems,
        hasAnyScenarios,
        selectedGroupHasScenarios,
        isSearchActive,
        searchQuery,
    ) { items, hasAnyScenario, selectedGroupHasScenarios, isSearchActive, searchQuery ->
        ListDisplayState(
            items = items,
            hasAnyScenario = hasAnyScenario,
            selectedGroupHasScenarios = selectedGroupHasScenarios,
            isSearchActive = isSearchActive,
            searchQuery = searchQuery,
        )
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    private val listDisplayState = combine(isLoaded, listDisplayContentState) { loaded, content ->
        content.copy(isLoaded = loaded)
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    val uiState: StateFlow<ScenarioListUiState?> = listDisplayState
        .map { listDisplayState ->
        ScenarioListUiState(
            menuUiState = ScenarioListUiState.Menu.Selection(
                searchEnabled = listDisplayState.hasAnyScenario,
            ),
            listContent = listDisplayState.items,
            isLoaded = listDisplayState.isLoaded,
            hasAnyScenario = listDisplayState.hasAnyScenario,
            selectedGroupHasScenarios = listDisplayState.selectedGroupHasScenarios,
            isSearchActive = listDisplayState.isSearchActive,
            searchQuery = listDisplayState.searchQuery,
        )
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )

    /**
     * Update the action search query.
     * @param query the new query.
     */
    fun updateSearchQuery(query: String) {
        searchQuery.value = query
        filteredScenarioListUseCase.updateSearchQuery(query)
    }

    fun openSearch() {
        isSearchActive.value = true
    }

    fun closeSearch() {
        isSearchActive.value = false
        updateSearchQuery("")
    }

    fun applyScenarioSort(config: ScenarioSortConfig) {
        viewModelScope.launch {
            sortConfigRepository.setSortConfig(config)
        }
    }

    fun selectGroupFilter(filter: ScenarioGroupFilter) {
        viewModelScope.launch {
            groupingRepository.selectFilter(filter)
        }
    }

    suspend fun createGroup(name: String): ScenarioGroupSaveResult =
        groupingRepository.createGroup(name)

    suspend fun renameGroup(oldName: String, newName: String): ScenarioGroupSaveResult =
        groupingRepository.renameGroup(oldName, newName)

    fun deleteGroup(groupName: String) {
        viewModelScope.launch {
            groupingRepository.deleteGroup(groupName)
        }
    }

    fun assignGroup(item: ScenarioListUiState.Item.ScenarioItem, groupName: String?) {
        viewModelScope.launch {
            groupingRepository.assignGroup(item.toGroupTarget(), groupName)
        }
    }



    /**
     * Delete a click scenario.
     *
     * This will also delete all child entities associated with the scenario.
     *
     * @param item the scenario to be deleted.
     */
    fun deleteScenario(item: ScenarioListUiState.Item.ScenarioItem) {
        viewModelScope.launch(Dispatchers.IO) {
            smartRepository.deleteScenario(Identifier(databaseId = item.scenarioId))
            groupingRepository.removeAssignment(item.toGroupTarget())
        }
    }
}

internal data class ScenarioSearchInput(val isActive: Boolean, val query: String)

private data class ListDisplayState(
    val isLoaded: Boolean = false,
    val items: List<ScenarioListUiState.Item>,
    val hasAnyScenario: Boolean,
    val selectedGroupHasScenarios: Boolean,
    val isSearchActive: Boolean,
    val searchQuery: String,
)

private fun ScenarioListUiState.Item.ScenarioItem.toGroupTarget(): ScenarioGroupTarget =
    ScenarioGroupTarget(scenarioId = scenarioId)
