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
package com.xm.zidonghua.feature.smart.config.data.events

import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.data.ActionsEditor
import com.xm.zidonghua.feature.smart.config.data.base.ListEditor

import kotlinx.coroutines.flow.StateFlow

internal class RulesEditor(
    private val onDeleteEvent: (RuleEvent) -> Unit,
    parentItem: StateFlow<Scenario?>,
): ListEditor<RuleEvent, Scenario>(canBeEmpty = true, parentItem = parentItem) {

    val actionHistory = com.xm.zidonghua.feature.smart.config.data.DraftHistory<List<Action>>()

    val conditionsEditor: ListEditor<Condition, RuleEvent> = ListEditor(
        onListUpdated = ::onEditedEventConditionsUpdated,
        canBeEmpty = true,
        parentItem = editedItem,
    )

    val actionsEditor = ActionsEditor(
        ::onEditedEventActionsUpdated,
        parentItem = editedItem
    )

    override fun startItemEdition(item: RuleEvent) {
        actionHistory.clear()
        super.startItemEdition(item)
        conditionsEditor.startEdition(item.conditions)
        actionsEditor.startEdition(item.actions)
    }

    override fun deleteEditedItem() {
        val editedItem = editedItem.value ?: return
        onDeleteEvent(editedItem)
        super.deleteEditedItem()
    }

    override fun stopItemEdition() {
        actionHistory.clear()
        actionsEditor.stopEdition()
        conditionsEditor.stopEdition()
        super.stopItemEdition()
    }

    fun deleteAllEventToggleReferencing(event: RuleEvent) {
        val events = editedList.value ?: return

        val newEvents = events.mapNotNull { scenarioEvent ->
            if (scenarioEvent.id == event.id) return@mapNotNull null // Skip same item

            val newActions = scenarioEvent.actions.map { it.withoutEventReference(event.id) }

            copyEventWithNewChildren(scenarioEvent, actions = newActions)
        }

        updateList(newEvents)
    }

    private fun Action.withoutEventReference(targetId: Identifier): Action = when (this) {
        is ToggleEvent -> copy(eventToggles = eventToggles.filterNot { it.targetEventId == targetId })
        is ConditionalActionGroup -> copy(
            thenActions = thenActions.map { it.withoutEventReference(targetId) },
            elseActions = elseActions.map { it.withoutEventReference(targetId) },
        )
        else -> this
    }

    private fun onEditedEventActionsUpdated(actions: List<Action>) {
        editedItem.value?.let { event ->
            updateEditedItem(copyEventWithNewChildren(event, actions = actions))
        }
    }

    private fun onEditedEventConditionsUpdated(conditions: List<Condition>) {
        val editedEvent = editedItem.value ?: return

        actionsEditor.editedList.value?.let { actions ->
            val newActions = actions.toMutableList()
            actions.forEach { action ->
                when {
                    // Skip all actions but clicks
                    action !is Click -> return@forEach

                    // Nothing to do on user selected position
                    action.positionType == Click.PositionType.USER_SELECTED -> return@forEach

                    // Condition was referenced and used by an action, delete it
                    editedEvent.conditionOperator == AND && conditions.find { action.clickOnConditionId == it.id } == null ->
                        newActions.remove(action)

                    // Condition was referenced but not used by an action, delete the reference
                    editedEvent.conditionOperator == OR && action.clickOnConditionId != null ->
                        newActions[newActions.indexOf(action)] = action.copy(clickOnConditionId = null)
                }
            }

            actionsEditor.updateList(newActions)
        }

        editedItem.value?.let { event ->
            updateEditedItem(copyEventWithNewChildren(event, conditions = conditions))
        }
    }

    private fun copyEventWithNewChildren(
        event: RuleEvent,
        conditions: List<Condition> = event.conditions,
        actions: List<Action> = event.actions,
    ): RuleEvent = event.copy(conditions = conditions, actions = actions)

}
