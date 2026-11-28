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
package com.xm.zidonghua.feature.smart.config.domain.usecase.copy.references

import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.text.findCounterReferences
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.ChangeCounter
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.Intent
import com.xm.zidonghua.core.domain.model.action.Notification
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.action.SetText
import com.xm.zidonghua.core.domain.model.action.Swipe
import com.xm.zidonghua.core.domain.model.action.SystemAction
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.model.ItemWithMissingReferences
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.model.MissingCopyReference

import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.domain.ext.counterReadNames
import javax.inject.Inject


/**
 * For a given Action, get all possible missing references to another item in the current scenario.
 */
class GetActionMissingReferencesUseCase @Inject constructor(
    private val editionRepository: EditionRepository,
    private val smartRepository: IRepository,
) {

    suspend operator fun invoke(
        action: Action,
        eventsToCopy: List<RuleEvent> = emptyList(),
    ): ItemWithMissingReferences.ActionItem {

        // We want to check for conflict on the resulting list, allowing cross-referenced items within the same copy
        val copyResultEvents: Map<Identifier, RuleEvent> = buildMap {
            putAll(editionRepository.editionState.getAllEditedEvents().map { event -> event.id to event })
            putAll(eventsToCopy.map { event -> event.id to event })
        }

        val missingReferences = when (action) {
            is Touch -> emptyList()
            is WaitCondition -> action.allConditions().flatMap { it.counterReadNames() }.distinct()
                .filter { editionRepository.editionState.getCounter(it) == null }.map { MissingCopyReference.CounterReference(it) }
            is ConditionalActionGroup -> buildList {
                addAll(action.allConditions().flatMap { it.counterReadNames() }.distinct().filter { editionRepository.editionState.getCounter(it) == null }.map { MissingCopyReference.CounterReference(it) })
                val parents = copyResultEvents.values.map { event -> if (event.id == action.eventId) event.copyBase(conditions = action.conditionSet.conditions) else event }
                (action.thenActions + action.elseActions).forEach { addAll(invoke(it, parents).missingReferences) }
            }.distinct()
            is ChangeCounter -> action.getMissingReferences()
            is Click -> action.getMissingReferences(copyResultEvents)
            is Notification -> action.getMissingReferences()
            is SetText -> action.getMissingReferences()
            is ToggleEvent -> action.getMissingReferences(copyResultEvents)

            // Nothing is referenced in those actions
            is Intent,
            is Pause,
            is Swipe,
            is RunScene,
            is SystemAction -> emptyList()
        }

        return ItemWithMissingReferences.ActionItem(
            item = action,
            missingReferences = missingReferences,
        )
    }

    private fun ChangeCounter.getMissingReferences(): List<MissingCopyReference> =
        buildList {
            if (editionRepository.editionState.getCounter(counterName) == null) {
                add(MissingCopyReference.CounterReference(counterName))
            }

            if (operationValue is CounterOperationValue.Counter) {
                val valueCounterName = (operationValue as CounterOperationValue.Counter).value
                if (editionRepository.editionState.getCounter(valueCounterName) == null) {
                    add(MissingCopyReference.CounterReference(valueCounterName))
                }
            }
        }

    private suspend fun Click.getMissingReferences(copyResultEvents: Map<Identifier, RuleEvent>): List<MissingCopyReference> {
        if (positionType != Click.PositionType.ON_DETECTED_CONDITION) return emptyList()

        val conditionId = clickOnConditionId ?: return emptyList()
        val isFound = copyResultEvents[eventId]?.conditions
            ?.find { condition -> condition.id == conditionId } != null
        if (isFound) return emptyList()

        val name = smartRepository.getConditionName(conditionId) ?: return emptyList()
        return listOf(MissingCopyReference.ScreenConditionReference(name = name, conditionId = conditionId))
    }

    private fun Notification.getMissingReferences(): List<MissingCopyReference> =
        messageText.findCounterReferences()
            .filter { counterName -> editionRepository.editionState.getCounter(counterName) == null }
            .map { counterName -> MissingCopyReference.CounterReference(counterName) }

    private fun SetText.getMissingReferences(): List<MissingCopyReference> =
        text.findCounterReferences()
            .filter { counterName -> editionRepository.editionState.getCounter(counterName) == null }
            .map { counterName -> MissingCopyReference.CounterReference(counterName) }

    private suspend fun ToggleEvent.getMissingReferences(copyResultEvents: Map<Identifier, RuleEvent>): List<MissingCopyReference> {
        if (toggleAll) return emptyList()

        // We don't want one error per toggle, as if one is valid, all them of will most likely be
        // Just take the first one found, UI forces an update in batches anyway
        val invalidToggle = eventToggles.find { toggle ->
            toggle.targetEventId?.let { targetEventId ->
                !copyResultEvents.contains(targetEventId)
            } ?: false
        } ?: return emptyList()

        val name = invalidToggle.targetEventId
            ?.let { eventId -> smartRepository.getEventName(eventId) }
            ?: "Unknown"

        return listOf(MissingCopyReference.EventToggleReference(name))
    }
}
