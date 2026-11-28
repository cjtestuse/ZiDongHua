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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.xm.zidonghua.feature.smart.config.domain

import android.util.Log

import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.intent.IntentExtra
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.data.ScenarioEditor
import com.xm.zidonghua.feature.smart.config.domain.model.IEditionState

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

import javax.inject.Inject
import javax.inject.Singleton


@Singleton
class EditionRepository @Inject constructor(
    private val repository: IRepository,
    private val bitmapRepository: BitmapRepository,
) {

    /** Keep tracks of all changes in the currently edited scenario. */
    private val scenarioEditor: ScenarioEditor = ScenarioEditor()

    /** Provides creators for all elements in an edited scenario. */
    val editedItemsBuilder: EditedItemsBuilder = EditedItemsBuilder(bitmapRepository, scenarioEditor)
    /** Provides the states of all elements in the edited scenario. */
    val editionState: IEditionState = EditionState(scenarioEditor)

    /** Resolve reference labels from current definitions without changing the configuration draft. */
    val sceneNamesForDisplay: Flow<Map<com.xm.zidonghua.core.base.identifier.Identifier, String>>
        get() = repository.scenarioSummaries
            .map { scenes -> scenes.associate { it.id to it.name } }
            .distinctUntilChanged()

    /** Tells if the editions made on the scenario are synchronized with the database values. */
    val isEditionSynchronized: Flow<Boolean> = scenarioEditor.editedScenario
        .map { it == null }
    /** Tells if the user is currently editing a scenario. */
    val isEditingScenario: Flow<Boolean> = scenarioEditor.editedScenario
        .map { it?.id != null }
    /** Tells if the user is currently editing an event. */
    val isEditingEvent: Flow<Boolean> = scenarioEditor.currentEventEditor
        .flatMapLatest { eventsEditor -> eventsEditor?.editedItem ?: flowOf(null) }
        .map { it?.id != null }
    /** Tells if the user is currently editing a condition. */
    val isEditingCondition: Flow<Boolean> = scenarioEditor.currentEventEditor
        .flatMapLatest { eventsEditor -> eventsEditor?.conditionsEditor?.editedItem ?: flowOf(null) }
        .map { it?.id != null }
    /** Tells if the user is currently editing an action. */
    val isEditingAction: Flow<Boolean> = scenarioEditor.currentEventEditor
        .flatMapLatest { eventsEditor -> eventsEditor?.actionsEditor?.editedItem ?: flowOf(null) }
        .map { it?.id != null }
    /** Tells if the user is currently editing an Intent Extra. */
    val isEditingIntentExtra: Flow<Boolean> = scenarioEditor.currentEventEditor
        .flatMapLatest { eventsEditor -> eventsEditor?.actionsEditor?.intentExtraEditor?.editedItem ?: flowOf(null) }
        .map { it?.id != null }

    val timingWorkspace = TimingWorkspace(repository, scenarioEditor::timingConfiguration,
        scenarioEditor::replaceTimingConfiguration, editedItemsBuilder::newActionIdentifier,
        cloneGuard = { guard, ruleId -> editedItemsBuilder.createNewActionFrom(guard, ruleId) })
    fun timingConfiguration() = scenarioEditor.timingConfiguration()
    fun beginTimingEdit(scene: com.xm.zidonghua.core.domain.timing.TimingScene, rule: RuleEvent) = scenarioEditor.beginTimingEdit(scene, rule)
    fun endTimingEdit() = scenarioEditor.endTimingEdit()

    // --- SCENARIO

    /** Set the scenario to be configured. */
    suspend fun startEdition(scenarioId: Long): Boolean {
        val scenario = repository.getScenario(scenarioId) ?: run {
            Log.e(TAG, "Can't start edition, scenario $scenarioId not found")
            return false
        }

        Log.d(TAG, "Start edition of scenario $scenarioId")

        scenarioEditor.startEdition(
            scenario = scenario,
            rules = repository.getRules(scenarioId),
            counters = repository.getCounters(scenarioId),
        )
        timingWorkspace.start(kotlinx.coroutines.flow.merge(
            scenarioEditor.editedScenario.map { Unit }, scenarioEditor.editedRulesListState.map { Unit },
            scenarioEditor.editedCountersListState.map { Unit }, editionState.editedEventState.map { Unit },
            editionState.editedActionState.map { Unit }, repository.scenarioSummaries.map { Unit }))
        return true
    }

    /** Save editions changes in the database. */
    suspend fun saveEditions(): Boolean {
        Log.d(TAG, "Save editions")

        val root = scenarioEditor.timingConfiguration() ?: return false
        val updateResult = timingWorkspace.saveRelated(root)

        // In case of error, do not stop the edition
        if (!updateResult) return false

        timingWorkspace.stop()
        scenarioEditor.stopEdition()
        editedItemsBuilder.resetBuilder()

        return true
    }

    /** Cancel all changes made during the edition. */
    suspend fun stopEdition() {
        Log.d(TAG, "Stop edition")
        timingWorkspace.stop()
        scenarioEditor.stopEdition()
        bitmapRepository.deleteImageConditionBitmaps(editedItemsBuilder.newImageConditionsPaths)
        editedItemsBuilder.resetBuilder()
    }

    /** Update the currently edited scenario. */
    fun updateEditedScenario(scenario: Scenario): Unit = scenarioEditor.updateEditedScenario(scenario)

    fun recordingDraft(context: android.content.Context, rules: Boolean, insertionIndex: Int): com.xm.zidonghua.core.domain.recording.RecordingDraft {
        val rollbackHistory = scenarioEditor.recordingHistoryRollback(rules)
        var firstMutation = true
        fun checkpoint() {
            if (!firstMutation) return
            if (rules) scenarioEditor.rememberRules() else scenarioEditor.rememberActions()
            firstMutation = false
        }
        val destination = if (rules) com.xm.zidonghua.core.domain.recording.RecordingDestination.Rules(
            read = { editionState.getAllEditedEvents().sortedBy { it.priority } },
            replace = { checkpoint(); scenarioEditor.updateRulesOrder(it.mapIndexed { index, event -> event.copy(priority = index) }, remember = false) },
            newRule = { editedItemsBuilder.createNewRule(context) },
        ) else com.xm.zidonghua.core.domain.recording.RecordingDestination.Actions(
            readRule = { requireNotNull(editionState.getEditedEvent()) }, replace = { checkpoint(); scenarioEditor.updateActionsOrder(it.mapIndexed { index, action -> action.copyBase(priority = index) }) })
        return com.xm.zidonghua.core.domain.recording.RecordingDraft(destination, insertionIndex,
            editedItemsBuilder::newActionIdentifier, context.getString(com.xm.zidonghua.feature.smart.config.R.string.item_pause_title),
            onClosed = { confirmed -> if (!confirmed) rollbackHistory() })
    }

    val canUndoRules get() = scenarioEditor.canUndoRules
    val canUndoActions get() = scenarioEditor.canUndoActions
    fun undoRules() = scenarioEditor.undoRules()
    fun undoActions() = scenarioEditor.undoActions()
    fun deleteRules(ids: Set<com.xm.zidonghua.core.base.identifier.Identifier>) = scenarioEditor.deleteRules(ids)
    fun copyRules(ids: Set<com.xm.zidonghua.core.base.identifier.Identifier>) {
        val items = editionState.getAllEditedEvents()
        val selected = items.filter { it.id in ids }
        if (selected.isEmpty()) return
        val copies = selected.map { editedItemsBuilder.createNewRuleFrom(it) }
        // Preserve references between copied rules as well as their internal condition references.
        val targets = selected.zip(copies).associate { it.first.id to it.second.id }
        fun remap(action: Action): Action = when (action) {
            is com.xm.zidonghua.core.domain.model.action.ToggleEvent -> action.copy(eventToggles = action.eventToggles.map { toggle ->
                toggle.copy(targetEventId = targets[toggle.targetEventId] ?: toggle.targetEventId)
            })
            is com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup -> action.copy(
                thenActions = action.thenActions.map(::remap), elseActions = action.elseActions.map(::remap))
            else -> action
        }
        val index = items.indexOfLast { it.id in ids } + 1
        val result = items.toMutableList(); result.addAll(index, copies.map { it.copy(actions = it.actions.map(::remap)) })
        updateRulesOrder(result)
    }
    fun copyActions(ids: Set<com.xm.zidonghua.core.base.identifier.Identifier>) {
        val items = editionState.getEditedEventActions<Action>().orEmpty()
        val copies = items.filter { it.id in ids }.map { editedItemsBuilder.createNewActionFrom(it) }
        if (copies.isEmpty()) return
        val result = items.toMutableList(); result.addAll(items.indexOfLast { it.id in ids } + 1, copies)
        updateActionsOrder(result)
    }
    fun deleteActions(ids: Set<com.xm.zidonghua.core.base.identifier.Identifier>) {
        updateActionsOrder(editionState.getEditedEventActions<Action>().orEmpty().filterNot { it.id in ids })
    }

    fun clearScenarioRules() = scenarioEditor.clearRules()
    /** Update the priority of the events in the scenario. */
    fun updateRulesOrder(newEvents: List<RuleEvent>) {
        scenarioEditor.updateRulesOrder(
            newEvents.mapIndexed { index, event -> event.copy(priority = index) }
        )
    }

    /** Commit a copy only after its editor completes, resolving the source's current position. */
    fun insertEditedRuleAfter(sourceId: com.xm.zidonghua.core.base.identifier.Identifier): Boolean {
        val copy = editionState.getEditedEvent() ?: return false
        val list = editionState.getAllEditedEvents().toMutableList()
        val index = list.indexOfFirst { it.id == sourceId }
        stopEventEdition()
        if (index < 0 || list.any { it.id == copy.id }) return false
        list.add(index + 1, copy); updateRulesOrder(list); return true
    }
    fun insertEditedActionAfter(sourceId: com.xm.zidonghua.core.base.identifier.Identifier): Boolean {
        val copy = editionState.getEditedAction<Action>() ?: return false
        val list = editionState.getEditedEventActions<Action>().orEmpty().toMutableList()
        val index = list.indexOfFirst { it.id == sourceId }
        stopActionEdition()
        if (index < 0 || list.any { it.id == copy.id }) return false
        list.add(index + 1, copy); updateActionsOrder(list); return true
    }

    fun addNewCounter(counter: Counter) {
        scenarioEditor.addCounter(counter)
    }

    fun updateCounter(counter: Counter) {
        scenarioEditor.updateCounter(counter)
    }

    fun deleteCounter(counter: Counter) {
        scenarioEditor.deleteCounter(counter)
    }

    fun saveCounterEditionsAsReference() {
        scenarioEditor.saveCountersEditionAsReference()
    }

    val inlineEditorDepth: Int get() = scenarioEditor.inlineEditorDepth
    val isInlineEditor: Boolean get() = scenarioEditor.isInlineEditor
    fun pushInlineEditor(event: RuleEvent, branch: com.xm.zidonghua.core.domain.timing.TimingBranch? = null) = scenarioEditor.pushInlineEditor(event, branch)
    fun popInlineEditor(): RuleEvent = scenarioEditor.popInlineEditor()

    // --- EVENT

    fun startEventEdition(event: RuleEvent) =
        scenarioEditor.startEventEdition(event)
    fun updateEditedEvent(event: RuleEvent) =
        scenarioEditor.updateEditedEvent(event)
    /** Clear only the current action draft, including an inline action group. */
    fun clearEventActions() {
        stopActionEdition()
        updateActionsOrder(emptyList())
    }

    fun updateActionsOrder(actions: List<Action>) {
        if (actions == editionState.getEditedEventActions<Action>()) return
        scenarioEditor.rememberActions()
        scenarioEditor.updateActionsOrder(
            actions.mapIndexed { index, action -> action.copyBase(priority = index) }
        )
    }
    fun updateConditionsOrder(conditions: List<Condition>) {
        scenarioEditor.updateConditionsOrder(conditions.mapIndexed { index, condition ->
            if (condition is ScreenCondition) condition.copyCondition(priority = index) else condition
        })
    }

    fun updateScreenConditionsOrder(screenConditions: List<ScreenCondition>) {
        scenarioEditor.updateScreenConditionsOrder(
            screenConditions.mapIndexed { index, imgCond -> imgCond.copyCondition(priority = index) }
        )
    }

    fun upsertEditedEvent() =
        scenarioEditor.upsertEditedEvent()
    fun deleteEditedEvent() =
        scenarioEditor.deleteEditedEvent()
    fun stopEventEdition(): Unit =
        scenarioEditor.stopEventEdition()


    // --- CONDITION

    fun startConditionEdition(condition: Condition) =
        scenarioEditor.currentEventEditor.value?.conditionsEditor?.startItemEdition(condition)
    fun updateEditedCondition(condition: Condition) =
        scenarioEditor.currentEventEditor.value?.conditionsEditor?.updateEditedItem(condition)
    fun upsertEditedCondition() {
        scenarioEditor.currentEventEditor.value?.actionHistory?.clear()
        scenarioEditor.currentEventEditor.value?.conditionsEditor?.upsertEditedItem()
    }
    fun deleteEditedCondition() {
        scenarioEditor.currentEventEditor.value?.actionHistory?.clear()
        scenarioEditor.currentEventEditor.value?.conditionsEditor?.deleteEditedItem()
    }
    fun stopConditionEdition() =
        scenarioEditor.currentEventEditor.value?.conditionsEditor?.stopItemEdition()


    // --- ACTION

    fun startActionEdition(action: Action) =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.startItemEdition(action)
    fun updateEditedAction(action: Action) =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.updateEditedItem(action)
    fun upsertEditedAction() {
        scenarioEditor.rememberActions()
        scenarioEditor.currentEventEditor.value?.actionsEditor?.upsertEditedItem()
    }
    fun deleteEditedAction() {
        scenarioEditor.rememberActions()
        scenarioEditor.currentEventEditor.value?.actionsEditor?.deleteEditedItem()
    }
    fun stopActionEdition() =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.stopItemEdition()


    // --- INTENT EXTRA

    fun startIntentExtraEdition(extra: IntentExtra<out Any>) =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.intentExtraEditor?.startItemEdition(extra)
    fun updateEditedIntentExtra(extra: IntentExtra<out Any>) =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.intentExtraEditor?.updateEditedItem(extra)
    fun upsertEditedIntentExtra() =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.intentExtraEditor?.upsertEditedItem()
    fun deleteEditedIntentExtra() =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.intentExtraEditor?.deleteEditedItem()
    fun stopIntentExtraEdition() =
        scenarioEditor.currentEventEditor.value?.actionsEditor?.intentExtraEditor?.stopItemEdition()
}


/** Tag for logs */
private const val TAG = "EditionRepository"
