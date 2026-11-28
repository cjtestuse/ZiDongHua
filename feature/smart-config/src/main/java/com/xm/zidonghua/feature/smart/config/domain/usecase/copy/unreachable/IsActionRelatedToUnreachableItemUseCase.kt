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
package com.xm.zidonghua.feature.smart.config.domain.usecase.copy.unreachable

import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.text.findCounterReferences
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

import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.domain.ext.counterReadNames
import javax.inject.Inject

class IsActionRelatedToUnreachableItemUseCase @Inject constructor(
    private val editionRepository: EditionRepository,
) {

    operator fun invoke(action: Action, eventsToCopy: List<RuleEvent> = emptyList()): Boolean {
        // We want to check for conflict on the resulting list, allowing cross-referenced items within the same copy
        val copyResultEvents: Map<Identifier, RuleEvent> = buildMap {
            putAll(editionRepository.editionState.getAllEditedEvents().map { event -> event.id to event })
            putAll(eventsToCopy.map { event -> event.id to event })
        }

        return when (action) {
            is Touch -> false
            is WaitCondition -> action.allConditions().any { it.counterReadNames().any { name -> editionRepository.counterIsUnreachable(name) } }
            is ConditionalActionGroup -> action.allConditions().any { it.counterReadNames().any { name -> editionRepository.counterIsUnreachable(name) } } ||
                (action.thenActions + action.elseActions).any { invoke(it, copyResultEvents.values.map { event -> if (event.id == action.eventId) event.copyBase(conditions = action.conditionSet.conditions) else event }) }
            is ChangeCounter -> action.isRelatedToUnreachableItem()
            is Click -> action.isRelatedToUnreachableItem(copyResultEvents)
            is Notification -> action.isRelatedToUnreachableItem()
            is SetText -> action.isRelatedToUnreachableItem()
            is ToggleEvent -> action.isRelatedToUnreachableItem(copyResultEvents)

            // Nothing is referenced in those actions
            is Pause,
            is Swipe,
            is Intent,
            is RunScene,
            is SystemAction -> false
        }
    }

    private fun ChangeCounter.isRelatedToUnreachableItem(): Boolean {
        if (editionRepository.counterIsUnreachable(counterName)) return true

        return when (val ctnValue = operationValue) {
            is CounterOperationValue.Counter -> editionRepository.counterIsUnreachable(ctnValue.value)
            is CounterOperationValue.Number -> false
        }
    }

    private fun Click.isRelatedToUnreachableItem(copyResultEvents: Map<Identifier, RuleEvent>): Boolean {
        if (positionType == Click.PositionType.ON_DETECTED_CONDITION) {
            clickOnConditionId?.let { conditionId ->
                return copyResultEvents[eventId]?.conditions
                    ?.find { condition -> condition.id == conditionId } == null
            }
        }

        return false
    }

    private fun Notification.isRelatedToUnreachableItem(): Boolean {
        messageText.findCounterReferences().forEach { counterName ->
            if (editionRepository.counterIsUnreachable(counterName)) return true
        }

        return false
    }

    private fun SetText.isRelatedToUnreachableItem(): Boolean {
        text.findCounterReferences().forEach { counterName ->
            if (editionRepository.counterIsUnreachable(counterName)) return true
        }

        return false
    }

    private fun ToggleEvent.isRelatedToUnreachableItem(copyResultEvents: Map<Identifier, RuleEvent>): Boolean {
        if (toggleAll) return false

        eventToggles.forEach { toggle ->
            if (!copyResultEvents.contains(toggle.targetEventId)) return true
        }

        return false
    }

    private fun EditionRepository.counterIsUnreachable(counterName: String): Boolean =
        editionState.getCounter(counterName) == null
}
