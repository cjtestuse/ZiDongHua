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
package com.xm.zidonghua.feature.smart.config.domain.usecase.counter

import com.xm.zidonghua.core.domain.model.action.RunScene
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
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.counter.model.CounterReference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.model.action.*
import javax.inject.Inject
import kotlin.collections.forEach

class GetCounterReadReferencesUseCase @Inject constructor(
    private val editionRepository: EditionRepository,
) {

    operator fun invoke(): Flow<Map<String, Set<CounterReference>>> =
        editionRepository.editionState.allEditedEventsFlow
            .map { events -> events.findCounterReferences() }

    private fun List<RuleEvent>.findCounterReferences(): Map<String, Set<CounterReference>> =
        buildMap {
            this@findCounterReferences.forEach { event ->
                event.allConditions().getConditionsCounterReadReferences(event).forEach { (counterName, references) ->
                    addReferences(counterName, references)
                }
                event.allActions().getActionsCounterReferences(event).forEach { (counterName, references) ->
                    addReferences(counterName, references)
                }
            }
        }

    private fun List<Condition>.getConditionsCounterReadReferences(event: RuleEvent): Map<String, Set<CounterReference>> =
        buildMap {
            this@getConditionsCounterReadReferences.forEach { condition ->
                when (condition) {
                    is ScreenCondition.Number -> {
                        val counterValue = condition.counterValue
                        if (counterValue is CounterOperationValue.Counter) {
                            addReference(event, counterValue.value, condition)
                        }
                    }

                    is TriggerCondition.OnCounterCountReached -> {
                        addReference(event, condition.counterName, condition)

                        val operationValue = condition.counterValue
                        if (operationValue is CounterOperationValue.Counter) {
                            addReference(event, operationValue.value, condition)
                        }
                    }

                    is ScreenCondition.Color,
                    is ScreenCondition.Image,
                    is ScreenCondition.Text,
                    is TriggerCondition.OnBroadcastReceived,
                    is TriggerCondition.OnTimerReached -> Unit
                }
            }
        }

    private fun List<Action>.getActionsCounterReferences(event: RuleEvent): Map<String, Set<CounterReference>> =
        buildMap {
            this@getActionsCounterReferences.forEach { action ->
                when (action) {
                    is Notification -> {
                        action.messageText.findCounterReferences().forEach { counterName ->
                            addReference(event, counterName, action)
                        }
                    }

                    is SetText -> {
                        action.text.findCounterReferences().forEach { counterName ->
                            addReference(event, counterName, action)
                        }
                    }

                    is ChangeCounter -> {
                        val operationValue = action.operationValue
                        if (operationValue is CounterOperationValue.Counter) {
                            addReference(event, operationValue.value, action)
                        }
                    }

                    is Touch, is WaitCondition, is ConditionalActionGroup,
                    is Click,
                    is Intent,
                    is Pause,
                    is RunScene,
            is SystemAction,
                    is Swipe,
                    is ToggleEvent -> Unit
                }
            }
        }

    private fun MutableMap<String, Set<CounterReference>>.addReference(event: RuleEvent, counterName: String, condition: Condition) {
        put(
            counterName,
            getOrDefault(counterName, emptySet()) + CounterReference.ConditionElement(event, condition)
        )
    }

    private fun MutableMap<String, Set<CounterReference>>.addReference(event: RuleEvent, counterName: String, action: Action) {
        put(
            counterName,
            getOrDefault(counterName, emptySet()) + CounterReference.ActionElement(event, action)
        )
    }

    private fun MutableMap<String, Set<CounterReference>>.addReferences(counterName: String, references: Set<CounterReference>) {
        put(
            counterName,
            getOrDefault(counterName, emptySet()) + references
        )
    }
}
