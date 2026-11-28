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
package com.xm.zidonghua.feature.smart.config.domain.model

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle
import com.xm.zidonghua.core.domain.model.action.intent.IntentExtra
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario

import kotlinx.coroutines.flow.Flow

interface IEditionState {

    // Edited Scenario
    val scenarioCompleteState: Flow<EditedElementState<EditedScenarioState>>
    val scenarioState: Flow<EditedElementState<Scenario>>

    // Edited scene rules and counters
    val allEditedEventsFlow: Flow<List<RuleEvent>>
    val editedRulesState: Flow<EditedListState<RuleEvent>>
    val allEditedCountersFlow: Flow<List<Counter>>
    val editedCountersState: Flow<EditedListState<Counter>>

    // Edited RuleEvent
    val editedEventState: Flow<EditedElementState<RuleEvent>>

    // Edited RuleEvent child conditions
    val editedEventConditionsState: Flow<EditedListState<Condition>>
    val editedEventScreenConditionsState: Flow<EditedListState<ScreenCondition>>
    val editedScreenConditionState: Flow<EditedElementState<ScreenCondition>>
    val editedEventTriggerConditionsState: Flow<EditedListState<TriggerCondition>>
    val editedTriggerConditionState: Flow<EditedElementState<TriggerCondition>>

    // Edited RuleEvent child Actions
    val editedEventActionsState: Flow<EditedListState<Action>>
    val editedActionState: Flow<EditedElementState<Action>>

    // Edited Actions child items (IntentExtra and EventToggles)
    val editedActionIntentExtrasState: Flow<EditedListState<IntentExtra<out Any>>>
    val editedIntentExtraState: Flow<EditedElementState<IntentExtra<out Any>>>
    val editedActionEventTogglesState: Flow<EditedListState<EventToggle>>

    // Edited items getters
    fun getScenario(): Scenario?
    fun getAllEditedCounters(): List<Counter>
    fun getCounter(name: String): Counter?
    fun getAllEditedEvents(): List<RuleEvent>
    fun getEditedEvent(): RuleEvent?
    fun <T : Action> getEditedEventActions(): List<T>?
    fun <T : Condition> getEditedEventConditions(): List<T>?
    fun <T : Condition> getEditedCondition(): T?
    fun <T : Action> getEditedAction(): T?
    fun getEditedIntentExtra(): IntentExtra<out Any>?
    fun getEditedActionEventToggles(): List<EventToggle>?


    /** Check if this event id is set for one of the edited events. */
    fun isEventIdValidInEditedScenario(eventId: Identifier): Boolean

    /** Check if the edited RuleEvent is referenced by an Action in the edited scenario. */
    fun isEditedEventReferencedByAction(): Boolean

    /**
     * Check if the edited Condition is referenced by a Click Action in the edited event.
     * If the edited event is set to OR, do not consider the reference as true.
     */
    fun isEditedConditionReferencedByClick(): Boolean
}
