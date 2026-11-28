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
package com.xm.zidonghua.feature.smart.config.domain

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.base.interfaces.sortedByPriority
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle
import com.xm.zidonghua.core.domain.model.action.intent.IntentExtra
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.data.ScenarioEditor
import com.xm.zidonghua.feature.smart.config.domain.model.EditedElementState
import com.xm.zidonghua.feature.smart.config.domain.model.EditedListState
import com.xm.zidonghua.feature.smart.config.domain.model.EditedScenarioState
import com.xm.zidonghua.feature.smart.config.domain.model.IEditionState

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
internal class EditionState internal constructor(
    private val editor: ScenarioEditor,
) : IEditionState {

    override val scenarioCompleteState: Flow<EditedElementState<EditedScenarioState>> =
        combine(
            editor.editedScenarioState,
            editor.editedRulesListState,
            editor.editedCountersListState,
        ) { scenario, rules, counters ->

            if (scenario.value == null || rules.value == null || counters.value == null)
                return@combine EditedElementState(value = null, hasChanged = false, canBeSaved = false)

            EditedElementState(
                value = EditedScenarioState(scenario.value, rules.value),
                hasChanged = scenario.hasChanged || rules.hasChanged || counters.hasChanged,
                canBeSaved = scenario.canBeSaved && rules.canBeSaved && counters.canBeSaved,
            )
        }

    override val scenarioState: Flow<EditedElementState<Scenario>> =
        editor.editedScenarioState

    override val editedRulesState: Flow<EditedListState<RuleEvent>> =
        editor.editedRulesListState.map { listState ->
            listState.copy(value = listState.value?.sortedByPriority()?.toList() ?: emptyList())
        }

    override val allEditedCountersFlow: Flow<List<Counter>> =
        combine(editor.allEditedCounters, editor.timingContext) { counters, context -> context?.counters ?: counters.orEmpty() }

    override val editedCountersState: Flow<EditedListState<Counter>> =
        editor.editedCountersListState

    override val allEditedEventsFlow : Flow<List<RuleEvent>> =
        editor.allEditedEvents

    override val editedEventState: Flow<EditedElementState<RuleEvent>> =
        editor.currentEventEditor.flatMapLatest { eventEditor ->
            eventEditor?.editedItemState ?: emptyFlow()
        }

    override val editedEventConditionsState: Flow<EditedListState<Condition>> =
        editor.currentEventEditor.flatMapLatest { eventEditor ->
            eventEditor?.conditionsEditor?.listState ?: emptyFlow()
        }

    override val editedEventScreenConditionsState: Flow<EditedListState<ScreenCondition>> =
        editedEventConditionsState.map { state ->
            val indexes = state.value.orEmpty().indices.filter { state.value!![it] is ScreenCondition }
            EditedListState(indexes.map { state.value!![it] as ScreenCondition },
                indexes.map { state.itemValidity[it] }, state.hasChanged, state.canBeSaved)
        }

    override val editedScreenConditionState: Flow<EditedElementState<ScreenCondition>> =
        editor.currentEventEditor.flatMapLatest { it?.conditionsEditor?.editedItemState ?: emptyFlow() }
            .map { EditedElementState(it.value as? ScreenCondition, it.hasChanged, it.canBeSaved) }

    override val editedEventTriggerConditionsState: Flow<EditedListState<TriggerCondition>> =
        editedEventConditionsState.map { state ->
            val indexes = state.value.orEmpty().indices.filter { state.value!![it] is TriggerCondition }
            EditedListState(indexes.map { state.value!![it] as TriggerCondition },
                indexes.map { state.itemValidity[it] }, state.hasChanged, state.canBeSaved)
        }

    override val editedTriggerConditionState: Flow<EditedElementState<TriggerCondition>> =
        editor.currentEventEditor.flatMapLatest { it?.conditionsEditor?.editedItemState ?: emptyFlow() }
            .map { EditedElementState(it.value as? TriggerCondition, it.hasChanged, it.canBeSaved) }

    override val editedEventActionsState: Flow<EditedListState<Action>> =
        editor.currentEventEditor.flatMapLatest { eventEditor ->
            eventEditor?.actionsEditor?.listState ?: emptyFlow()
        }

    override val editedActionState: Flow<EditedElementState<Action>> =
        editor.currentEventEditor.flatMapLatest { eventEditor ->
            eventEditor?.actionsEditor?.editedItemState ?: emptyFlow()
        }

    override val editedActionIntentExtrasState: Flow<EditedListState<IntentExtra<out Any>>> =
        editor.currentEventEditor.flatMapLatest { eventEditor ->
            eventEditor?.actionsEditor?.intentExtraEditor?.listState  ?: emptyFlow()
        }

    override val editedIntentExtraState: Flow<EditedElementState<IntentExtra<out Any>>> =
        editor.currentEventEditor.flatMapLatest { eventEditor ->
            eventEditor?.actionsEditor?.intentExtraEditor?.editedItemState  ?: emptyFlow()
        }

    override val editedActionEventTogglesState: Flow<EditedListState<EventToggle>> =
        editor.currentEventEditor.flatMapLatest { eventEditor ->
            eventEditor?.actionsEditor?.eventToggleEditor?.listState  ?: emptyFlow()
        }

    override fun getScenario(): Scenario? =
        editor.timingContext.value?.scenario ?: editor.editedScenario.value

    override fun getAllEditedCounters(): List<Counter> =
        editor.timingContext.value?.counters ?: editor.getAllEditedCounters()

    override fun getCounter(name: String): Counter? =
        getAllEditedCounters().firstOrNull { it.counterName == name }

    override fun getAllEditedEvents(): List<RuleEvent> =
        editor.timingContext.value?.rules ?: editor.getAllEditedEvents()

    override fun getEditedEvent(): RuleEvent? =
        editor.currentEventEditor.value?.editedItem?.value

    @Suppress("UNCHECKED_CAST")
    override fun <T : Action> getEditedEventActions(): List<T>? =
        editor.currentEventEditor.value?.actionsEditor?.editedList?.value as List<T>?

    @Suppress("UNCHECKED_CAST")
    override fun <T : Condition> getEditedEventConditions(): List<T>? =
        editor.currentEventEditor.value?.conditionsEditor?.editedList?.value as List<T>?

    @Suppress("UNCHECKED_CAST")

    override fun <T : Condition> getEditedCondition(): T? =
        editor.currentEventEditor.value?.conditionsEditor?.editedItem?.value as T?

    @Suppress("UNCHECKED_CAST")

    override fun <T : Action> getEditedAction(): T? =
        editor.currentEventEditor.value?.actionsEditor?.editedItem?.value as T?

    override fun getEditedIntentExtra(): IntentExtra<out Any>? =
        editor.currentEventEditor.value?.actionsEditor?.intentExtraEditor?.editedItem?.value

    override fun getEditedActionEventToggles(): List<EventToggle>? =
        editor.currentEventEditor.value?.actionsEditor?.editedItem?.value?.let { action ->
            if (action is ToggleEvent) action.eventToggles
            else null
        }

    override fun isEventIdValidInEditedScenario(eventId: Identifier): Boolean =
        getAllEditedEvents().find { eventId == it.id } != null

    override fun isEditedEventReferencedByAction(): Boolean {
        val event = getEditedEvent() ?: return false
        val scenarioEvents = getAllEditedEvents()

        return scenarioEvents.find { scenarioEvent ->
            if (scenarioEvent.id == event.id) return@find false

            scenarioEvent.actions.find { action ->
                action is ToggleEvent && !action.toggleAll && action.eventToggles.find { it.targetEventId == event.id } != null
            } != null
        } != null
    }

    override fun isEditedConditionReferencedByClick(): Boolean {
        val event = getEditedEvent() ?: return false
        if (event.conditionOperator == OR) return false

        val condition = getEditedCondition<Condition>() ?: return false
        val actions = editor.currentEventEditor.value?.actionsEditor?.editedList?.value ?: return false

        return actions.find { action ->
            action is Click && action.clickOnConditionId == condition.id
        } != null
    }
}
