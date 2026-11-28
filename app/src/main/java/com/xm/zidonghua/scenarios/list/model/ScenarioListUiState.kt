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
package com.xm.zidonghua.scenarios.list.model

import androidx.annotation.IntRange

import com.xm.zidonghua.R
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary

/**
 * Ui State for the [com.xm.zidonghua.scenarios.list.ScenarioListFragment]
 *
 * @param menuUiState the ui state for the action bar menu
 * @param listContent the content of the scenario list
 */
data class ScenarioListUiState(
    val menuUiState: Menu,
    val listContent: List<Item>,
    val isLoaded: Boolean,
    val hasAnyScenario: Boolean,
    val selectedGroupHasScenarios: Boolean,
    val isSearchActive: Boolean,
    val searchQuery: String,
) {

    val showLoadingState: Boolean
        get() = !isLoaded

    val showRegularEmptyState: Boolean
        get() = isLoaded && !hasAnyScenario

    val showSearchIdleState: Boolean
        get() = isLoaded && isSearchActive && searchQuery.isBlank()

    val showSearchEmptyState: Boolean
        get() = isLoaded && hasAnyScenario && searchQuery.isNotBlank() && listContent.isEmpty()

    val showGroupEmptyState: Boolean
        get() = isLoaded && hasAnyScenario && searchQuery.isBlank() && !selectedGroupHasScenarios

    val showFilteredEmptyState: Boolean
        get() = isLoaded && hasAnyScenario && searchQuery.isBlank() && selectedGroupHasScenarios && listContent.isEmpty()

    /** Ui state of the action menu. */
    sealed class Menu(
        val searchItemState: Item = Item(false),
        val settingsItemState: Item = Item(false),
    ) {

        /**
         * Defines a menu item in the action bar.
         *
         * @param visible true if it should be visible, false if not.
         * @param enabled true if the user can interact with it, false if not.
         * @param iconAlpha the alpha to apply to the icon.
         */
        data class Item(
            val visible: Boolean,
            val enabled: Boolean = true,
            @field:IntRange(from = 0, to = 255) val iconAlpha: Int = 255,
        )

        data class Selection(
            private val searchEnabled: Boolean,
        ) : Menu(
            searchItemState = Item(searchEnabled),
            settingsItemState = Item(true),
        )
    }

    sealed class Item {

        data class GroupHeader(
            val title: String,
            val groupName: String?,
        ) : Item()

        sealed class ScenarioItem(
            val scenarioId: Long,
            val displayName: String,
            val iconRes: Int,
        ) : Item() {

            abstract val groupName: String?
            abstract val lastStartTimestamp: Long
            abstract val startCount: Long

            sealed class Empty(
                scenarioId: Long,
                displayName: String,
                iconRes: Int,
            ) : ScenarioItem(scenarioId, displayName, iconRes) {

                data class Scene(
                    val summary: ScenarioSummary,
                    override val groupName: String? = null,
                    override val lastStartTimestamp: Long,
                    override val startCount: Long,
                ) : Empty(
                    scenarioId = summary.id.databaseId,
                    displayName = summary.name,
                    iconRes = R.drawable.ic_smart,
                )

            }

            sealed class Valid(
                scenarioId: Long,
                displayName: String,
                iconRes: Int,
            ) : ScenarioItem(scenarioId, displayName, iconRes) {

                data class Scene(
                    val summary: ScenarioSummary,
                    override val groupName: String? = null,
                    override val lastStartTimestamp: Long,
                    override val startCount: Long,
                ) : Valid(
                    scenarioId = summary.id.databaseId,
                    displayName = summary.name,
                    iconRes = R.drawable.ic_smart,
                )

            }
        }
    }
}
