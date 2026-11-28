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
package com.xm.zidonghua.feature.smart.config.ui.copy.event

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.GetRulesForCopyUseCase
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.model.EventsForCopy
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.unreachable.IsEventRelatedToUnreachableItemUseCase
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getIconRes
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.toUiRule

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import kotlin.collections.forEach

/** View model for the [EventCopyDialog]. */
@OptIn(ExperimentalCoroutinesApi::class)
class EventCopyViewModel @Inject constructor(
    getRulesForCopyUseCase: GetRulesForCopyUseCase,
    private val isEventRelatedToUnreachableItemUseCase: IsEventRelatedToUnreachableItemUseCase,
    private val editionRepository: EditionRepository,
) : ViewModel() {

    private val searchQuery = MutableStateFlow<String?>(null)
    private val checkedForCopy: MutableStateFlow<Map<Identifier, RuleEvent>> = MutableStateFlow(emptyMap())

    private val eventsToCopy: Flow<EventsForCopy> = getRulesForCopyUseCase()

    private val allCopyItems: Flow<List<EventCopyItem>> =
        combine(eventsToCopy, checkedForCopy) { events, checked ->
            buildList {
                if (events.thisScenario.isNotEmpty()) {
                    add(EventCopyItem.Header(R.string.list_header_copy_event_this))
                    addAll(events.thisScenario.toCopyItems(checked).sortedBy { it.name })
                }
                if (events.otherScenario.isNotEmpty()) {
                    add(EventCopyItem.Header(R.string.list_header_copy_event_all))
                    addAll(events.otherScenario.toCopyItems(checked).sortedBy { it.name })
                }
            }
        }

    val uiState: StateFlow<EventCopyUiState?> = allCopyItems
        .combine(searchQuery) { allItems, query ->
            val items = if (query == null) allItems
            else if (query.isBlank()) emptyList()
            else allItems
                .filterIsInstance<EventCopyItem.EventItem>()
                .filter { item -> item.name.contains(query, true) }
            EventCopyUiState(items, query)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)

    fun toggleCheckedForCopy(event: RuleEvent) {
        checkedForCopy.update { old ->
            if (old.contains(event.id)) old - event.id
            else old + (event.id to event)
        }
    }

    fun updateSearchQuery(query: String?) {
        searchQuery.update { query?.trim() }
    }

    fun getEventsCopy(): List<RuleEvent> =
        uiState.value?.items?.mapNotNull { item ->
            if (item !is EventCopyItem.EventItem || !item.checked) return@mapNotNull null
            item.uiEvent.event.createCopy()
        } ?: emptyList()

    fun eventsCopyShouldWarnUser(copyEvents: List<RuleEvent>): Boolean {
        copyEvents.forEach { event ->
            if (isEventRelatedToUnreachableItemUseCase(event, copyEvents)) return true
        }

        return false
    }

    fun saveCopyEvents(eventCopies: List<RuleEvent>) {
        eventCopies.forEach { event ->
            editionRepository.startEventEdition(event)
            editionRepository.upsertEditedEvent()
        }
    }

    private fun RuleEvent.createCopy(): RuleEvent =
        editionRepository.editedItemsBuilder.createNewRuleFrom(this)

    private fun List<RuleEvent>.toCopyItems(checked: Map<Identifier, RuleEvent>): List<EventCopyItem.EventItem> = map { event ->
        EventCopyItem.EventItem.Image(
                name = event.name,
                uiEvent = event.toUiRule(inError = !event.isComplete()),
                actionsIcons = event.actions.map { it.getIconRes() },
                checked = checked.contains(event.id),
            )

    }
}
