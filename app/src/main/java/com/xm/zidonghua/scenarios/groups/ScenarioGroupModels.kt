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
package com.xm.zidonghua.scenarios.groups


sealed interface ScenarioGroupFilter {
    data object All : ScenarioGroupFilter
    data object Ungrouped : ScenarioGroupFilter
    data class Group(val name: String) : ScenarioGroupFilter
}

data class ScenarioGroupSummary(
    val groups: List<String>,
    val selectedFilter: ScenarioGroupFilter,
    val hasUngroupedScenarios: Boolean,
)

data class ScenarioGroupUiState(
    val visible: Boolean = false,
    val groups: List<String> = emptyList(),
    val selectedFilter: ScenarioGroupFilter = ScenarioGroupFilter.All,
    val hasUngroupedScenarios: Boolean = false,
)

data class ScenarioGroupTarget(
    val scenarioId: Long,
) {
    fun toStorageKey(): String = "scene:$scenarioId"
}

enum class ScenarioGroupSaveResult {
    SUCCESS,
    EMPTY_NAME,
    DUPLICATE_NAME,
    TOO_LONG,
}
