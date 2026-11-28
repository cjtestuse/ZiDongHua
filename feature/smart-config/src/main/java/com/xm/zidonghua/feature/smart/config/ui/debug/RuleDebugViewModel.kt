package com.xm.zidonghua.feature.smart.config.ui.debug

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.feature.smart.config.ui.action.selection.standardActionChoices
import com.xm.zidonghua.core.processing.domain.RuleDebugEdit
import com.xm.zidonghua.core.processing.domain.RuleDebugSession
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionConfigurator
import com.xm.zidonghua.feature.smart.config.ui.action.brief.createAction
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeChoice
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class RuleDebugViewModel(
    private val edition: EditionRepository,
    private val processing: SmartProcessingRepository,
    scenarios: IRepository,
    private val editorRule: RuleEvent? = null,
) : ViewModel(), ActionConfigurator {
    val isEditorScope: Boolean get() = editorRule != null

    private fun draftEvents(): List<RuleEvent> {
        val current = edition.editionState.getEditedEvent()
        if (isEditorScope) return listOfNotNull(current?.takeIf { it.id == editorRule?.id })
        return edition.editionState.getAllEditedEvents().map { event ->
            current?.takeIf { it.id == event.id } ?: event
        }
    }
    private val initialEvents = if (editorRule != null) listOf(editorRule) else draftEvents()
    val session = if (editorRule != null) RuleDebugSession(editorRule) else RuleDebugSession(initialEvents.filter { it.isComplete() })
    val state = session.state
    val sceneNamesForDisplay = edition.sceneNamesForDisplay
    private val initialCounters = edition.editionState.getAllEditedCounters().toList()
    private var started = false
    private var nestedEditContext = false
    private var editMode = RuleDebugEdit.CURRENT
    init {
        edition.editionState.getScenario()?.let { session.configureSceneRounds(it.executionCount, it.isExecutionInfinite) }
        ensureEditedRule()
    }

    private fun ensureEditedRule() {
        val target = state.value.event
        if (edition.editionState.getEditedEvent()?.id == target.id) return
        edition.upsertEditedEvent()
        edition.startEventEdition(target)
    }

    fun next() { ensureEditedRule(); session.next() }
    fun getDebugRules() = session.editedEvents()
    fun selectSingleRule(rule: RuleEvent) {
        if (session.selectSingleRule(rule.id)) ensureEditedRule()
    }
    fun selectSequence() {
        if (isEditorScope) return
        if (session.selectSequence()) ensureEditedRule()
    }
    private val choices = edition.editionState.editedEventState.map { standardActionChoices(!edition.isInlineEditor) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, standardActionChoices(!edition.isInlineEditor))

    fun start(context: Context) {
        if (started) return
        started = true
        val scenario = edition.editionState.getScenario() ?: return
        processing.startRuleDebug(context, scenario,
            if (isEditorScope) session.editedEvents() else edition.editionState.getAllEditedEvents(),
            edition.editionState.getAllEditedCounters(), session)
    }

    fun beginEdit(mode: RuleDebugEdit): Boolean {
        if (!session.beginEdit()) return false
        ensureEditedRule()
        editMode = mode
        state.value.editLocation?.takeIf { it.thenBranch != null }?.let { location ->
            val group = state.value.event.actions[location.rootIndex] as ConditionalActionGroup
            edition.pushInlineEditor(state.value.event.copy(conditions = if (location.thenBranch == true) group.conditionSet.conditions else emptyList(),
                conditionOperator = group.conditionSet.operator, actions = if (location.thenBranch == true) group.thenActions else group.elseActions))
            nestedEditContext = true
        }
        return true
    }

    override fun getActionTypeChoices() = standardActionChoices(!edition.isInlineEditor)
    override fun createAction(context: Context, choice: ActionTypeChoice) = edition.createAction(context, choice)
    override fun startActionEdition(action: Action) { edition.startActionEdition(action) }
    override fun upsertEditedAction() {
        val action = edition.editionState.getEditedAction<Action>() ?: return dismissEditedAction()
        applyEdit(listOf(action))
    }
    override fun removeEditedAction() { applyEdit(emptyList()) }
    override fun dismissEditedAction() {
        edition.stopActionEdition()
        if (nestedEditContext && edition.isInlineEditor) edition.popInlineEditor()
        nestedEditContext = false
        session.cancelEdit()
    }

    private fun applyEdit(replacements: List<Action>) {
        val (ordered, pending) = buildRuleDebugEdit(state.value, editMode, replacements)
        session.updateCounters(edition.editionState.getAllEditedCounters())
        edition.stopActionEdition()
        if (nestedEditContext && edition.isInlineEditor) edition.popInlineEditor()
        nestedEditContext = false
        if (session.finishEdit(ordered, pending)) edition.updateActionsOrder(ordered)
        else { session.cancelEdit(); session.rejectEdit("编辑结果不完整，条件动作组至少需要一个条件满足时的动作") }
    }

    fun stop() {
        session.stop()
        if (started) processing.stopDetection()
        started = false
    }

    fun interruptStep() = session.interruptStep()

    fun hasChanges(): Boolean = draftEvents() != initialEvents ||
        edition.editionState.getAllEditedCounters() != initialCounters

    suspend fun finishEdition(save: Boolean): Boolean {
        // This debugger is a child of the rule editor: edits remain in its existing draft.
        if (isEditorScope) {
            if (nestedEditContext || edition.editionState.getEditedAction<Action>() != null) dismissEditedAction()
            return true
        }
        if (save) {
            edition.upsertEditedEvent()
            return edition.saveEditions()
        }
        edition.stopEdition()
        return true
    }
    fun discardEdition() { if (!isEditorScope) viewModelScope.launch(Dispatchers.IO) { edition.stopEdition() } }
    override fun onCleared() { stop() }
}

/** Use the waiting action, or the last executed action at a completed boundary, as the edit anchor. */
internal fun buildRuleDebugEdit(
    current: com.xm.zidonghua.core.processing.domain.RuleDebugState,
    mode: RuleDebugEdit,
    replacements: List<Action>,
): Pair<List<Action>, com.xm.zidonghua.core.base.identifier.Identifier?> {
    val anchor = current.editAction ?: return current.event.actions to null
    val location = current.editLocation ?: return current.event.actions to null
    val nestedGroup = current.event.actions.getOrNull(location.rootIndex) as? ConditionalActionGroup
    val index = if (location.thenBranch != null) location.childIndex else location.rootIndex
    val completed = current.phase != com.xm.zidonghua.core.processing.domain.RuleDebugPhase.ACTIONS
    val actions = (if (location.thenBranch != null && nestedGroup != null)
        if (location.thenBranch == true) nestedGroup.thenActions else nestedGroup.elseActions
        else current.event.actions).toMutableList()
    var pending = if (completed) null else anchor.id
    when (mode) {
        RuleDebugEdit.CURRENT -> {
            actions.removeAt(index)
            actions.addAll(index, replacements)
            pending = if (completed) replacements.firstOrNull()?.id else actions.getOrNull(index)?.id
        }
        RuleDebugEdit.BEFORE, RuleDebugEdit.AFTER -> if (replacements.isNotEmpty()) {
            actions.addAll(index + if (mode == RuleDebugEdit.AFTER) 1 else 0, replacements)
            if (completed || mode == RuleDebugEdit.BEFORE) pending = replacements.first().id
        }
    }
    val ordered = actions.mapIndexed { index, item -> item.copyBase(priority = index) }
    if (location.thenBranch == null || nestedGroup == null) return ordered to pending
    val group = if (location.thenBranch == true) nestedGroup.copy(thenActions = ordered) else nestedGroup.copy(elseActions = ordered)
    return current.event.actions.mapIndexed { root, action -> if (root == location.rootIndex) group else action } to pending
}
