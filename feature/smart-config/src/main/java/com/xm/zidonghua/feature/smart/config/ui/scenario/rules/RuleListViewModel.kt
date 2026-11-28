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
package com.xm.zidonghua.feature.smart.config.ui.scenario.rules

import android.content.Context

import androidx.lifecycle.ViewModel

import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.availability.IsRuleCopyAvailableUseCase
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.UiRule
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.toUiRule

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull

import javax.inject.Inject

class RuleListViewModel @Inject constructor(
    isScreenEventCopyAvailableUseCase: IsRuleCopyAvailableUseCase,
    internal val editionRepository: EditionRepository,
) : ViewModel() {

    /** Currently configured events. */
    val eventsItems = editionRepository.editionState.editedRulesState
        .mapNotNull { imageEventsState ->
            imageEventsState.value?.map { imageEvent ->
                imageEvent.toUiRule(inError = !imageEvent.isComplete())
            }
        }

    /** Scene-wide definitions, including newly created counters in the unsaved scene draft. */
    val counterCount = editionRepository.editionState.allEditedCountersFlow.map { it.size }

    /** Tells if the copy button should be visible or not. */
    val copyButtonIsVisible: Flow<Boolean> = isScreenEventCopyAvailableUseCase()

    /**
     * Creates a new event item.
     * @param context the Android context.
     * @return the new event item.
     */
    fun createNewEvent(context: Context): RuleEvent =
        editionRepository.editedItemsBuilder.createNewRule(context)

    fun copyRule(event: RuleEvent) = editionRepository.editedItemsBuilder.createNewRuleFrom(event)
    fun saveCopiedRule(source: RuleEvent) = editionRepository.insertEditedRuleAfter(source.id)

    fun clearRules() = editionRepository.clearScenarioRules()

    fun currentRuleCount() = editionRepository.editionState.getAllEditedEvents().size
    fun indexOf(event: RuleEvent): Int? = editionRepository.editionState.getAllEditedEvents()
        .indexOfFirst { it.id == event.id }.takeIf { it >= 0 }

    fun removeRule(event: RuleEvent) {
        if (indexOf(event) == null) return
        editionRepository.startEventEdition(event)
        editionRepository.deleteEditedEvent()
        editionRepository.stopEventEdition()
    }

    fun startEventEdition(event: RuleEvent) = editionRepository.startEventEdition(event)

    /** Add or update an event. If the event id is unset, it will be added. If not, updated. */
    fun saveEventEdition() = editionRepository.upsertEditedEvent()

    /** Delete an event. */
    fun deleteEditedEvent() = editionRepository.deleteEditedEvent()

    /** Drop all changes made to the currently edited event. */
    fun dismissEditedEvent() = editionRepository.stopEventEdition()

    /** Update the priority of the events in the scenario. */
    fun updateEventsPriority(uiEvents: List<UiRule>) =
        editionRepository.updateRulesOrder(
            uiEvents.map { it.event }
        )

}
