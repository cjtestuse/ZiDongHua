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
package com.xm.zidonghua.feature.smart.config.data

import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.data.events.RulesEditor
import com.xm.zidonghua.feature.smart.config.domain.model.EditedElementState
import com.xm.zidonghua.feature.smart.config.domain.model.EditedListState

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest

@OptIn(ExperimentalCoroutinesApi::class)
internal class ScenarioEditor {

    private val referenceScenario: MutableStateFlow<Scenario?> = MutableStateFlow(null)
    private val _editedScenario: MutableStateFlow<Scenario?> = MutableStateFlow(null)

    private val _currentEventEditor: MutableStateFlow<RulesEditor?> = MutableStateFlow(null)

    val editedScenario: StateFlow<Scenario?> = _editedScenario
    val editedScenarioState: Flow<EditedElementState<Scenario>> = combine(referenceScenario, _editedScenario) { ref, edit ->
        val hasChanged =
            if (ref == null || edit == null) false
            else ref != edit

        val canBeSaved = edit != null && edit.name.isNotBlank() && edit.isExecutionLimitValid() && edit.computeRate.isFinite() && edit.computeRate in 0.0..1000.0

        EditedElementState(edit, hasChanged, canBeSaved)
    }

    private val ruleHistory = DraftHistory<List<RuleEvent>>()
    val canUndoRules get() = ruleHistory.canUndo
    val canUndoActions: Flow<Boolean> = _currentEventEditor.flatMapLatest {
        it?.actionHistory?.canUndo ?: kotlinx.coroutines.flow.flowOf(false)
    }

    private fun snapshotRules() = getAllEditedEvents().map { it.draftSnapshot() }
    fun recordingHistoryRollback(rules: Boolean): () -> Unit {
        if (rules) { val previous = ruleHistory.checkpoint(); return { ruleHistory.restore(previous) } }
        val editor = currentEventEditor.value ?: return {}
        val previous = editor.actionHistory.checkpoint()
        return { if (currentEventEditor.value === editor) editor.actionHistory.restore(previous) }
    }
    fun rememberRules() { ruleHistory.record(snapshotRules()) }
    fun rememberActions() {
        val editor = currentEventEditor.value ?: return
        editor.actionHistory.record(editor.actionsEditor.editedList.value.orEmpty().map { it.draftSnapshot() })
    }
    fun undoRules(): Boolean {
        if (currentEventEditor.value?.editedItem?.value != null) return false
        val previous = ruleHistory.undo() ?: return false
        rulesEditor.updateList(previous); return true
    }
    fun undoActions(): Boolean {
        val editor = currentEventEditor.value ?: return false
        val previous = editor.actionHistory.undo() ?: return false
        editor.actionsEditor.stopItemEdition()
        editor.actionsEditor.updateList(previous); return true
    }

    private val rulesEditor = RulesEditor(::deleteAllReferencesToEvent, editedScenario)
    private val counterListEditor = CountersEditor()

    val currentEventEditor: StateFlow<RulesEditor?> = _currentEventEditor

    val allEditedCounters: StateFlow<List<Counter>?> = counterListEditor.editedList
    val editedCountersListState: Flow<EditedListState<Counter>> = counterListEditor.listState

    val allEditedEvents: Flow<List<RuleEvent>> = rulesEditor.allEditedItems

    val editedEvent: Flow<RuleEvent?> = currentEventEditor.flatMapLatest { eventsEditor ->
        eventsEditor?.editedItem ?: emptyFlow()
    }

    val editedRulesListState: Flow<EditedListState<RuleEvent>> = rulesEditor.listState
    fun startEdition(scenario: Scenario, rules: List<RuleEvent>, counters: List<Counter>) {
        ruleHistory.clear()
        referenceScenario.value = scenario
        _editedScenario.value = scenario

        counterListEditor.startEdition(counters)
        rulesEditor.startEdition(rules.mapIndexed { index, event -> event.copy(priority = index) })
    }

    fun startEventEdition(event: RuleEvent) {
        _currentEventEditor.value = rulesEditor
        currentEventEditor.value?.startItemEdition(event)
    }

    private val inlineEditors = java.util.ArrayDeque<RulesEditor>()
    val inlineEditorDepth: Int get() = inlineEditors.size
    val isInlineEditor: Boolean get() = inlineEditors.isNotEmpty()

    private val inlineBranches = java.util.ArrayDeque<com.xm.zidonghua.core.domain.timing.TimingBranch>()

    fun pushInlineEditor(event: RuleEvent, branch: com.xm.zidonghua.core.domain.timing.TimingBranch? = null) {
        inlineBranches.addLast(branch ?: com.xm.zidonghua.core.domain.timing.TimingBranch(event.id, false))
        inlineEditors.addLast(requireNotNull(_currentEventEditor.value))
        val editor = RulesEditor({}, editedScenario)
        editor.startEdition(listOf(event))
        editor.startItemEdition(event)
        _currentEventEditor.value = editor
    }

    fun popInlineEditor(): RuleEvent {
        check(inlineEditors.isNotEmpty())
        val editor = requireNotNull(_currentEventEditor.value)
        val draft = requireNotNull(editor.editedItem.value)
        inlineBranches.removeLast()
        _currentEventEditor.value = inlineEditors.removeLast()
        editor.stopEdition()
        return draft
    }

    fun updateEditedEvent(event: RuleEvent) {
        val editor = currentEventEditor.value ?: return
        if (editor.editedItem.value?.conditions != event.conditions || editor.editedItem.value?.conditionOperator != event.conditionOperator)
            editor.actionHistory.clear()
        editor.updateEditedItem(event)
    }

    fun updateActionsOrder(actions: List<Action>) =
        currentEventEditor.value?.actionsEditor?.updateList(actions)

    fun updateConditionsOrder(conditions: List<Condition>) {
        currentEventEditor.value?.actionHistory?.clear()
        currentEventEditor.value?.conditionsEditor?.updateList(conditions)
    }

    fun updateScreenConditionsOrder(screenConditions: List<ScreenCondition>) {
        currentEventEditor.value?.actionHistory?.clear()
        currentEventEditor.value?.conditionsEditor?.updateList(screenConditions)
    }

    fun upsertEditedEvent() {
        if (!isInlineEditor) rememberRules()
        currentEventEditor.value?.upsertEditedItem()
    }

    fun deleteEditedEvent() {
        if (!isInlineEditor) rememberRules()
        currentEventEditor.value?.deleteEditedItem()
    }

    /** One undo entry also restores cross-rule toggle references removed by deletion. */
    fun deleteRules(ids: Set<com.xm.zidonghua.core.base.identifier.Identifier>) {
        val targets = getAllEditedEvents().filter { it.id in ids }
        if (targets.isEmpty()) return
        rememberRules()
        targets.forEach { rulesEditor.startItemEdition(it); rulesEditor.deleteEditedItem() }
        stopEventEdition()
    }

    fun stopEventEdition() {
        currentEventEditor.value?.stopItemEdition()
        _currentEventEditor.value = null
    }

    fun stopEdition() {
        ruleHistory.clear()
        inlineEditors.clear()
        inlineBranches.clear()
        transientEditor = null
        timingContext.value = null
        _currentEventEditor.value = null
        rulesEditor.stopEdition()
        counterListEditor.stopEdition()

        referenceScenario.value = null
        _editedScenario.value = null
    }

    fun updateEditedScenario(item: Scenario) {
        _editedScenario.value ?: return
        _editedScenario.value = item
    }

    fun getCounter(name: String): Counter? =
        counterListEditor.getCounter(name)

    fun addCounter(item: Counter) {
        counterListEditor.addCounter(item)
    }

    fun updateCounter(item: Counter) {
        ruleHistory.clear(); currentEventEditor.value?.actionHistory?.clear()
        counterListEditor.updateCounter(item)
    }

    fun deleteCounter(item: Counter) {
        ruleHistory.clear(); currentEventEditor.value?.actionHistory?.clear()
        counterListEditor.deleteEditedCounter(item)
    }

    fun saveCountersEditionAsReference() {
        counterListEditor.saveEditionAsReference()
    }

    fun updateRulesOrder(newEvents: List<RuleEvent>, remember: Boolean = true) {
        if (newEvents == getAllEditedEvents()) return
        if (remember) rememberRules()
        rulesEditor.updateList(newEvents)
    }

    /** Clear only the current scene's rule draft, preserving its settings and counters. */
    fun clearRules() {
        if (_editedScenario.value == null) return
        if (getAllEditedEvents().isNotEmpty()) rememberRules()
        stopEventEdition()
        rulesEditor.updateList(emptyList())
    }

    fun getAllEditedEvents(): List<RuleEvent> = buildList {
        rulesEditor.editedList.value?.let { addAll(it) }
    }

    fun getAllEditedCounters(): List<Counter> =
        counterListEditor.editedList.value ?: emptyList()

    fun getEditedRulesCount(): Int =
        rulesEditor.editedList.value?.size ?: 0

    // A temporary condition editor must never replace or commit the user's current rule draft.
    private data class TransientEditor(val previous: RulesEditor?, val temporary: RulesEditor)
    private var transientEditor: TransientEditor? = null
    val timingContext = MutableStateFlow<com.xm.zidonghua.core.domain.timing.TimingScene?>(null)

    fun beginTimingEdit(scene: com.xm.zidonghua.core.domain.timing.TimingScene, rule: RuleEvent): Boolean {
        if (transientEditor != null) return false
        val temporary = RulesEditor({}, MutableStateFlow(scene.scenario))
        temporary.startEdition(scene.rules); temporary.startItemEdition(rule)
        transientEditor = TransientEditor(_currentEventEditor.value, temporary)
        timingContext.value = scene
        _currentEventEditor.value = temporary
        return true
    }
    fun endTimingEdit() {
        val frame = transientEditor ?: return
        _currentEventEditor.value = frame.previous
        frame.temporary.stopEdition()
        transientEditor = null; timingContext.value = null
    }

    /** Projects active rule/action/branch drafts into the same complete input used on the rule list. */
    fun timingConfiguration(): com.xm.zidonghua.core.domain.timing.TimingScene? {
        val scenario = editedScenario.value ?: return null
        val current = transientEditor?.previous ?: if (transientEditor == null) _currentEventEditor.value else null
        val root = inlineEditors.firstOrNull() ?: current
        var rule = root?.editedItem?.value
        if (rule != null) {
            var actions = rule.actions
            root?.actionsEditor?.editedItem?.value?.let { draft ->
                actions = actions.map { if (it.id == draft.id) draft else it }
            }
            if (inlineEditors.isNotEmpty()) {
                val branch = inlineBranches.first
                val leaf = current?.editedItem?.value?.actions.orEmpty()
                actions = actions.map { action ->
                    if (action.id != branch.actionId || action !is com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup) action
                    else if (branch.otherwise) action.copy(elseActions = leaf) else action.copy(thenActions = leaf)
                }
            }
            rule = rule.copy(actions = actions)
        }
        val rules = getAllEditedEvents().toMutableList()
        rule?.let { active ->
            val index = rules.indexOfFirst { it.id == active.id }
            if (index >= 0) rules[index] = active else rules.add(active)
        }
        return com.xm.zidonghua.core.domain.timing.TimingScene(scenario, rules, getAllEditedCounters())
    }

    fun replaceTimingConfiguration(value: com.xm.zidonghua.core.domain.timing.TimingScene) {
        check(transientEditor == null && value.scenario.id == editedScenario.value?.id)
        val current = _currentEventEditor.value
        val root = inlineEditors.firstOrNull() ?: current
        val activeId = root?.editedItem?.value?.id
        val committedIds = getAllEditedEvents().map { it.id }.toSet()
        rulesEditor.updateList(value.rules.filter { it.id != activeId || it.id in committedIds }.map { updated ->
            // Active edits stay uncommitted until the normal rule Save action.
            if (updated.id == activeId) getAllEditedEvents().firstOrNull { it.id == activeId } ?: updated else updated
        })
        value.rules.firstOrNull { it.id == activeId }?.let { rule ->
            root?.actionsEditor?.updateList(rule.actions)
            root?.actionsEditor?.editedItem?.value?.let { draft ->
                rule.actions.firstOrNull { it.id == draft.id }?.let { root.actionsEditor.updateEditedItem(it) }
            }
            if (inlineEditors.isNotEmpty()) {
                val branch = inlineBranches.first
                val group = rule.actions.firstOrNull { it.id == branch.actionId } as? com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup
                group?.let { current?.actionsEditor?.updateList(if (branch.otherwise) it.elseActions else it.thenActions) }
            }
        }
    }

    private fun deleteAllReferencesToEvent(event: RuleEvent) {
        rulesEditor.deleteAllEventToggleReferencing(event)
    }
}
