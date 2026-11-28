/*
 * Copyright (C) 2025 Kevin Buzeau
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

import android.content.Context
import com.xm.zidonghua.R
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.scenarios.groups.ScenarioGroupFilter
import com.xm.zidonghua.scenarios.groups.ScenarioGroupSummary
import com.xm.zidonghua.scenarios.groups.ScenarioGroupTarget
import com.xm.zidonghua.scenarios.groups.ScenarioGroupingRepository
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.xm.zidonghua.scenarios.list.sort.ScenarioSortConfig
import com.xm.zidonghua.scenarios.list.sort.ScenarioSortConfigRepository
import com.xm.zidonghua.scenarios.list.sort.ScenarioSortType

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject

class FilteredScenarioListUseCase @Inject constructor(
    @ApplicationContext context: Context,
    sortConfigRepository: ScenarioSortConfigRepository,
    private val groupingRepository: ScenarioGroupingRepository,
    smartRepository: IRepository,
) {
    private val defaultGroupName = context.getString(R.string.default_group_name)

    /** The currently searched scenario name. Blank if none. */
    private val searchQuery = MutableStateFlow("")

    private val refresh: MutableSharedFlow<Unit> = MutableSharedFlow(replay = 1)

    private val allScenarios: Flow<List<ScenarioListUiState.Item.ScenarioItem>> =
        combine(refresh, smartRepository.scenarioSummaries) { _, scenes -> scenes.map { it.toItem() } }
            .distinctUntilChanged().flowOn(Dispatchers.Default)

    val hasAnyScenarios: Flow<Boolean> = allScenarios
        .map { items -> items.isNotEmpty() }
        .distinctUntilChanged()

    val isLoaded: Flow<Boolean> = allScenarios
        .map { true }
        .onStart { emit(false) }
        .distinctUntilChanged()

    val groupSummary: Flow<ScenarioGroupSummary> =
        combine(
            allScenarios,
            groupingRepository.groups,
            groupingRepository.assignments,
            groupingRepository.selectedFilter,
        ) { scenarios, explicitGroups, assignments, selectedFilter ->
            val groups = (explicitGroups + scenarios.map { item ->
                assignments[item.toGroupTarget().toStorageKey()].normalizeGroupName(defaultGroupName)
            } + defaultGroupName).distinctIgnoreCase()
                .sortedWith(String.CASE_INSENSITIVE_ORDER)

            ScenarioGroupSummary(
                groups = groups,
                selectedFilter = selectedFilter.takeIf { it.isAvailable(groups) }
                    ?: ScenarioGroupFilter.Group(defaultGroupName),
                hasUngroupedScenarios = false,
            )
        }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    /** Flow upon the list of scenarios, filtered with the search query and ordered with the sort config */
    val orderedItems: Flow<List<ScenarioListUiState.Item>> =
        combine(
            allScenarios,
            searchQuery,
            sortConfigRepository.getSortConfig(),
            groupingRepository.assignments,
            groupSummary,
        ) { scenarios, searchQuery, sortConfig, assignments, groupSummary ->
            val scenariosWithGroups = scenarios
                .applyGroupNames(assignments, defaultGroupName)
            val allVisibleItems = scenariosWithGroups.sortAndFilter(sortConfig)
            val groupedItems = scenariosWithGroups
                .filterByGroup(groupSummary.selectedFilter, defaultGroupName)

            if (searchQuery.isBlank()) {
                groupedItems.sortAndFilter(sortConfig)
            } else {
                allVisibleItems
                    .filterByName(searchQuery)
                    .toSearchResultItems(context, defaultGroupName)
            }
        }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    val selectedGroupHasScenarios: Flow<Boolean> =
        combine(
            allScenarios,
            groupingRepository.assignments,
            groupSummary,
        ) { scenarios, assignments, groupSummary ->
            scenarios
                .applyGroupNames(assignments, defaultGroupName)
                .filterByGroup(groupSummary.selectedFilter, defaultGroupName)
                .isNotEmpty()
        }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    init {
        refresh.tryEmit(Unit)
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    suspend fun refresh() {
        refresh.emit(Unit)
    }

    private fun ScenarioSummary.toItem(): ScenarioListUiState.Item.ScenarioItem =
        if (eventCount == 0) ScenarioListUiState.Item.ScenarioItem.Empty.Scene(
            summary = this,
            lastStartTimestamp = stats?.lastStartTimestampMs ?: 0,
            startCount = stats?.startCount ?: 0
        )
        else ScenarioListUiState.Item.ScenarioItem.Valid.Scene(
            summary = this,
            lastStartTimestamp = stats?.lastStartTimestampMs ?: 0,
            startCount = stats?.startCount ?: 0
        )



}

private fun List<ScenarioListUiState.Item.ScenarioItem>.filterByName(
    filter: String
): List<ScenarioListUiState.Item.ScenarioItem> =
    mapNotNull { scenario ->
        if (scenario.displayName.contains(filter, true)) scenario else null
    }

private fun List<ScenarioListUiState.Item.ScenarioItem>.toSearchResultItems(
    context: Context,
    defaultGroupName: String,
): List<ScenarioListUiState.Item> {
    if (isEmpty()) return emptyList()

    val groupedItems = linkedMapOf<String?, MutableList<ScenarioListUiState.Item.ScenarioItem>>()
    forEach { item ->
        groupedItems.getOrPut(item.groupName.normalizeGroupName(defaultGroupName)) { mutableListOf() }.add(item)
    }

    return buildList {
        groupedItems.forEach { (groupName, items) ->
            add(
                ScenarioListUiState.Item.GroupHeader(
                    title = context.getDisplayGroupName(groupName, defaultGroupName),
                    groupName = groupName,
                ),
            )
            addAll(items)
        }
    }
}

internal fun List<ScenarioListUiState.Item.ScenarioItem>.applyGroupNames(
    assignments: Map<String, String>,
    defaultGroupName: String,
): List<ScenarioListUiState.Item.ScenarioItem> =
    map { item ->
        item.withGroupName(assignments[item.toGroupTarget().toStorageKey()].normalizeGroupName(defaultGroupName))
    }

private fun List<ScenarioListUiState.Item.ScenarioItem>.filterByGroup(
    filter: ScenarioGroupFilter,
    defaultGroupName: String,
): List<ScenarioListUiState.Item.ScenarioItem> =
    when (filter) {
        ScenarioGroupFilter.All -> filter { it.groupName == defaultGroupName }
        ScenarioGroupFilter.Ungrouped -> filter { it.groupName == defaultGroupName }
        is ScenarioGroupFilter.Group -> filter { it.groupName == filter.name.normalizeGroupName(defaultGroupName) }
    }

private fun Collection<ScenarioListUiState.Item.ScenarioItem>.sortAndFilter(
    sortConfig: ScenarioSortConfig,
): List<ScenarioListUiState.Item.ScenarioItem> {

    val filteredList = this

    return when (sortConfig.type) {
        ScenarioSortType.NAME ->
            filteredList.sortedBy { it.displayName }

        ScenarioSortType.RECENT ->
            filteredList.sortedByDescending { it.lastStartTimestamp }

        ScenarioSortType.MOST_USED ->
            filteredList.sortedByDescending { it.startCount }

        ScenarioSortType.CREATED ->
            filteredList.sortedWith(compareByDescending<ScenarioListUiState.Item.ScenarioItem> { it.createdAtMs }
                .thenByDescending { it.scenarioId })
    }
}

private fun ScenarioListUiState.Item.ScenarioItem.withGroupName(groupName: String?): ScenarioListUiState.Item.ScenarioItem =
    when (this) {
        is ScenarioListUiState.Item.ScenarioItem.Empty.Scene -> copy(groupName = groupName)
        is ScenarioListUiState.Item.ScenarioItem.Valid.Scene -> copy(groupName = groupName)
    }

private fun ScenarioListUiState.Item.ScenarioItem.toGroupTarget(): ScenarioGroupTarget =
    ScenarioGroupTarget(scenarioId = scenarioId)

private fun String?.normalizeGroupName(defaultGroupName: String): String =
    takeUnless { it.isNullOrBlank() } ?: defaultGroupName

private fun Context.getDisplayGroupName(groupName: String?, defaultGroupName: String): String =
    groupName.normalizeGroupName(defaultGroupName)

private fun ScenarioGroupFilter.isAvailable(groups: List<String>): Boolean =
    when (this) {
        ScenarioGroupFilter.All -> false
        ScenarioGroupFilter.Ungrouped -> false
        is ScenarioGroupFilter.Group -> groups.any { it == name }
    }

private fun List<String>.distinctIgnoreCase(): List<String> =
    fold(mutableListOf()) { accumulator, groupName ->
        if (accumulator.none { it.equals(groupName, ignoreCase = true) }) accumulator.add(groupName)
        accumulator
    }

private val ScenarioListUiState.Item.ScenarioItem.createdAtMs: Long
    get() = when (this) {
        is ScenarioListUiState.Item.ScenarioItem.Empty.Scene -> summary.createdAtMs
        is ScenarioListUiState.Item.ScenarioItem.Valid.Scene -> summary.createdAtMs
    }
