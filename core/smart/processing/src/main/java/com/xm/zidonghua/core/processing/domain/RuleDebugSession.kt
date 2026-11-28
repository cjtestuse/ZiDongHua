package com.xm.zidonghua.core.processing.domain

import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.common.actions.ActivityLaunchStatus
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.RepeatableGesture
import com.xm.zidonghua.core.domain.model.action.Swipe
import com.xm.zidonghua.core.domain.model.action.Touch
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class RuleDebugPhase { CONDITIONS, GROUP_CONDITION, ACTIONS, NEXT_RULE, ROUND_COMPLETED, COMPLETED, STOPPED }
enum class RuleDebugEdit { CURRENT, BEFORE, AFTER }
enum class RuleDebugMode { SINGLE, SEQUENCE }
enum class RuleDebugSkipReason { DISABLED, COOLDOWN, LIMIT }

data class RuleDebugActionResult(val action: Action, val repetition: Long, val error: String? = null,
    val launchNotice: ActivityLaunchStatus? = null, val conditions: List<ProcessedConditionResult> = emptyList(),
    val fulfilled: Boolean? = null)
data class RuleDebugResult(val event: RuleEvent, val conditions: List<ProcessedConditionResult>,
    val fulfilled: Boolean?, val skipped: RuleDebugSkipReason?, val actions: List<RuleDebugActionResult>)
data class RuleDebugState(
    val event: RuleEvent,
    val phase: RuleDebugPhase = RuleDebugPhase.CONDITIONS,
    val initialized: Boolean = false,
    val busy: Boolean = false,
    val editing: Boolean = false,
    val actionIndex: Int = 0,
    val branchSelection: Boolean? = null,
    val branchIndex: Int = -1,
    val groupIteration: Long = 1,
    val controlConditions: List<ProcessedConditionResult> = emptyList(),
    val repetition: Long = 1,
    val conditions: List<ProcessedConditionResult> = emptyList(),
    val conditionsFulfilled: Boolean? = null,
    val history: List<RuleDebugActionResult> = emptyList(),
    val error: String? = null,
    val mode: RuleDebugMode = RuleDebugMode.SINGLE,
    val ruleIndex: Int = 0,
    val ruleCount: Int = 1,
    val round: Long = 1,
    val sceneRound: Long = 1,
    val sceneRoundCount: Int? = null,
    val pendingSceneRound: Boolean = false,
    val skipReason: RuleDebugSkipReason? = null,
    val ruleCompleted: Boolean = false,
    val results: List<RuleDebugResult> = emptyList(),
    /** Return here after manually validating edits made at a completed boundary. */
    val completionPhase: RuleDebugPhase? = null,
) {
    val currentLocation get() = DebugActionLocation(actionIndex, branchSelection.takeIf { branchIndex >= 0 }, branchIndex)
    val currentAction: Action? get() = event.actionAt(currentLocation)
    val editLocation: DebugActionLocation? get() = if (phase == RuleDebugPhase.ACTIONS && currentAction != null) currentLocation
        else history.asReversed().firstNotNullOfOrNull { event.locateAction(it.action.id) }
    val editActionIndex: Int get() = editLocation?.rootIndex ?: -1
    val editAction: Action? get() = event.actionAt(editLocation)
    val canStep: Boolean get() = initialized && !busy && !editing && phase in
        setOf(RuleDebugPhase.CONDITIONS, RuleDebugPhase.GROUP_CONDITION, RuleDebugPhase.ACTIONS, RuleDebugPhase.NEXT_RULE, RuleDebugPhase.ROUND_COMPLETED)
    val canEdit: Boolean get() = initialized && !busy && !editing &&
        phase in setOf(RuleDebugPhase.ACTIONS, RuleDebugPhase.GROUP_CONDITION, RuleDebugPhase.NEXT_RULE, RuleDebugPhase.ROUND_COMPLETED,
            RuleDebugPhase.COMPLETED) && editAction != null
}

/** Paused editor drafts share one processor runtime; every check, injection and round needs confirmation. */
class RuleDebugSession private constructor(events: List<RuleEvent>, mode: RuleDebugMode) {
    constructor(initialEvent: RuleEvent) : this(listOf(initialEvent), RuleDebugMode.SINGLE)
    constructor(events: List<RuleEvent>) : this(events.sortedBy { it.priority }, RuleDebugMode.SEQUENCE)

    val initialEvents: List<RuleEvent> = events.toList().also {
        require(it.isNotEmpty() && it.map { event -> event.id }.distinct().size == it.size)
    }
    val initialEvent: RuleEvent get() = initialEvents.first()
    private val drafts = initialEvents.toMutableList()
    private val mutableState = MutableStateFlow(RuleDebugState(initialEvent, mode = mode, ruleCount = events.size))
    val state: StateFlow<RuleDebugState> = mutableState
    private val confirmations = Channel<Unit>(Channel.CONFLATED)
    private var runnerJob: Job? = null
    private var stepJob: Job? = null
    private var stepGeneration = 0L
    private var newRound = true
    @Volatile internal var counters: List<Counter> = emptyList()
        private set

    fun updateCounters(draftCounters: List<Counter>) { counters = draftCounters.toList() }
    @Synchronized fun editedEvents(): List<RuleEvent> = drafts.toList()
    fun configureSceneRounds(count: Int, infinite: Boolean) {
        mutableState.value = state.value.copy(sceneRoundCount = if (infinite) 0 else count)
    }

    /** Explicit scope changes preserve draft edits and runtime counters; they never execute anything. */
    @Synchronized fun selectSingleRule(id: Identifier): Boolean {
        val index = drafts.indexOfFirst { it.id == id }
        if (index < 0 || !canChangeScope()) return false
        newRound = true
        mutableState.value = RuleDebugState(drafts[index], initialized = true, ruleIndex = index,
            ruleCount = drafts.size, round = state.value.round, sceneRound = state.value.sceneRound, sceneRoundCount = state.value.sceneRoundCount)
        return true
    }

    @Synchronized fun selectSequence(): Boolean {
        if (!canChangeScope()) return false
        newRound = true
        mutableState.value = RuleDebugState(drafts.first(), initialized = true, mode = RuleDebugMode.SEQUENCE,
            ruleCount = drafts.size, round = state.value.round, sceneRound = state.value.sceneRound, sceneRoundCount = state.value.sceneRoundCount)
        return true
    }

    private fun canChangeScope() = state.value.initialized && !state.value.busy && !state.value.editing &&
        state.value.phase != RuleDebugPhase.STOPPED

    @Synchronized fun next(): Boolean = DiagnosticLog.traceSync(DiagnosticOperation.RULE_DEBUG, mapOf(DiagnosticMetric.KIND to 0L, DiagnosticMetric.RULE to state.value.ruleIndex.toLong(), DiagnosticMetric.ACTION to state.value.actionIndex.toLong()), sampled = false) { diagnostic ->
        val value = run original@ {
        if (!state.value.canStep) return@original false
        mutableState.value = state.value.copy(busy = true, error = null)
        return@original confirmations.trySend(Unit).isSuccess

        }
        if (!value) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.BUSY)
        value
}

    @Synchronized fun beginEdit(): Boolean = DiagnosticLog.traceSync(DiagnosticOperation.RULE_DEBUG, mapOf(DiagnosticMetric.KIND to 1L, DiagnosticMetric.RULE to state.value.ruleIndex.toLong(), DiagnosticMetric.ACTION to state.value.actionIndex.toLong()), sampled = false) { diagnostic ->
        val value = run original@ {
        if (!state.value.canEdit) return@original false
        mutableState.value = state.value.copy(editing = true)
        return@original true

        }
        if (!value) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.BUSY)
        value
}

    /** Editing never executes. A completed boundary is retained while its new draft is validated. */
    @Synchronized fun finishEdit(actions: List<Action>, pendingId: Identifier?): Boolean = DiagnosticLog.traceSync(DiagnosticOperation.RULE_DEBUG, mapOf(DiagnosticMetric.KIND to 2L, DiagnosticMetric.RULE to state.value.ruleIndex.toLong(), DiagnosticMetric.ACTION to state.value.actionIndex.toLong()), sampled = false) { diagnostic ->
        val value = run original@ {
        val old = state.value
        if (!old.editing || old.phase == RuleDebugPhase.STOPPED) return@original false
        val event = old.event.copy(actions = actions)
        if (actions.any { !event.isActionCompatible(it) } || actions.map { it.id }.distinct().size != actions.size)
            return@original false
        drafts[old.ruleIndex] = event
        val location = event.locateAction(pendingId)
        val index = location?.rootIndex ?: actions.size
        val pendingAction = event.actionAt(location)
        val completion = old.completionPhase ?: old.phase.takeUnless { it == RuleDebugPhase.ACTIONS }
        mutableState.value = old.copy(event = event, editing = false, actionIndex = index,
            branchSelection = location?.thenBranch, branchIndex = location?.childIndex ?: -1,
            repetition = if (old.phase != RuleDebugPhase.ACTIONS) 1
                else if (pendingAction?.copyBase(priority = 0) == old.currentAction?.copyBase(priority = 0)) old.repetition
                else pendingRepetition(pendingAction, old.history), error = null,
            completionPhase = completion.takeIf { index < actions.size },
            phase = if (index < actions.size) RuleDebugPhase.ACTIONS
                else completion ?: if (old.mode == RuleDebugMode.SEQUENCE) RuleDebugPhase.NEXT_RULE else RuleDebugPhase.COMPLETED)
        return@original true

        }
        if (!value) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.BUSY)
        value
}

    @Synchronized fun rejectEdit(message: String) { mutableState.value = state.value.copy(editing = false, error = message) }

    @Synchronized fun cancelEdit() {
        mutableState.value = state.value.copy(editing = false)
    }

    @Synchronized internal fun ready() {
        if (state.value.phase != RuleDebugPhase.STOPPED)
            mutableState.value = state.value.copy(initialized = true)
    }

    @Synchronized internal fun fail(message: String) {
        if (state.value.phase != RuleDebugPhase.STOPPED)
            mutableState.value = state.value.copy(busy = false, error = message)
    }

    @Synchronized fun stop() {
        confirmations.close()
        mutableState.value = state.value.copy(phase = RuleDebugPhase.STOPPED, busy = false, editing = false)
        runnerJob?.cancel()
    }

    /** Cancel the pending confirmation or current work while retaining the cursor and draft. */
    @Synchronized fun interruptStep() {
        if (!state.value.busy) return
        stepGeneration++
        confirmations.tryReceive()
        stepJob?.cancel()
        mutableState.value = state.value.copy(busy = false)
    }

    internal suspend fun run(
        checkConditions: suspend () -> Pair<Boolean, List<ProcessedConditionResult>>,
        execute: suspend (RuleEvent, Action) -> Unit,
        eligibility: (RuleEvent) -> RuleDebugSkipReason? = { null },
        onRuleCompleted: (RuleEvent) -> Unit = {},
        onRoundBoundary: () -> Unit = {},
        onSceneRoundCompleted: () -> Boolean = { false },
        startNextSceneRound: () -> Unit = {},
        launchNoticeProvider: () -> ActivityLaunchStatus? = { null },
        evaluateFlowConditions: suspend (RuleEvent, ConditionSet, Boolean) -> Pair<Boolean, List<ProcessedConditionResult>> = { _, _, _ -> error("条件调试环境不可用") },
    ) {
        val job = currentCoroutineContext()[Job]
        synchronized(this) { runnerJob = job }
        if (state.value.phase == RuleDebugPhase.STOPPED) return
        ready()
        for (ignored in confirmations) {
            val (before, generation) = synchronized(this) { state.value to stepGeneration }
            if (before.phase == RuleDebugPhase.STOPPED) break
            if (!before.busy) continue
            try {
                val after = coroutineScope {
                    val work = async(start = CoroutineStart.LAZY) {
                        when (before.phase) {
                            RuleDebugPhase.CONDITIONS -> {
                                if (newRound) { onRoundBoundary(); newRound = false }
                                val skipped = if (before.mode == RuleDebugMode.SEQUENCE) eligibility(before.event) else null
                                if (skipped != null) return@async before.copy(skipReason = skipped, phase = RuleDebugPhase.NEXT_RULE)
                                val (fulfilled, results) = checkConditions()
                                before.copy(conditions = results, conditionsFulfilled = fulfilled,
                                    phase = if (!fulfilled && before.mode == RuleDebugMode.SEQUENCE) RuleDebugPhase.NEXT_RULE
                                    else if (!fulfilled) RuleDebugPhase.CONDITIONS
                                    else if (before.event.actions.isEmpty()) RuleDebugPhase.COMPLETED
                                    else if (before.event.actionGroupRepetition.mode == ActionGroupRepeatMode.UNTIL) RuleDebugPhase.GROUP_CONDITION
                                    else RuleDebugPhase.ACTIONS)
                            }
                            RuleDebugPhase.GROUP_CONDITION -> {
                                val (ended, details) = evaluateFlowConditions(before.event, before.event.actionGroupRepetition.endConditions, true)
                                if (ended) {
                                    if (before.mode == RuleDebugMode.SEQUENCE && !before.ruleCompleted) onRuleCompleted(before.event)
                                    before.copy(controlConditions = details, ruleCompleted = before.mode == RuleDebugMode.SEQUENCE || before.ruleCompleted,
                                        phase = before.completionPhase ?: if (before.mode == RuleDebugMode.SEQUENCE) RuleDebugPhase.NEXT_RULE else RuleDebugPhase.COMPLETED)
                                } else before.copy(controlConditions = details, actionIndex = 0, branchSelection = null, branchIndex = -1,
                                    repetition = 1, phase = RuleDebugPhase.ACTIONS)
                            }
                            RuleDebugPhase.ACTIONS -> {
                                val action = checkNotNull(before.currentAction)
                                if (action is ConditionalActionGroup) {
                                    val (fulfilled, details) = evaluateFlowConditions(before.event, action.conditionSet, false)
                                    val children = if (fulfilled) action.thenActions else action.elseActions
                                    val history = before.history.filterNot { it.action.id == action.id } + RuleDebugActionResult(action, before.repetition,
                                        conditions = details, fulfilled = fulfilled)
                                    if (children.isNotEmpty()) return@async before.copy(branchSelection = fulfilled, branchIndex = 0, repetition = 1,
                                        controlConditions = details, history = history)
                                    val next = finishAction(before.copy(history = history), repeat = false)
                                    if (next.ruleCompleted && !before.ruleCompleted) onRuleCompleted(before.event)
                                    return@async next
                                }
                                val one = when (action) {
                                    is Click -> action.copy(repeatCount = 1, isRepeatInfinite = false)
                                    is Swipe -> action.copy(repeatCount = 1, isRepeatInfinite = false)
                                    is Touch -> action.copy(repeatCount = 1, isRepeatInfinite = false)
                                    else -> action
                                }
                                val actionOwner = before.branchSelection?.takeIf { before.branchIndex >= 0 }?.let { selection ->
                                    val group = before.event.actions[before.actionIndex] as ConditionalActionGroup
                                    before.event.copy(conditions = if (selection) group.conditionSet.conditions else emptyList(), conditionOperator = group.conditionSet.operator)
                                } ?: before.event
                                execute(actionOwner, one)
                                val repeat = action is RepeatableGesture && (action.isRepeatInfinite || before.repetition < action.repeatCount)
                                val history = before.history.filterNot { it.action.id == action.id } + RuleDebugActionResult(action, before.repetition,
                                    launchNotice = launchNoticeProvider())
                                val next = finishAction(before.copy(history = history), repeat)
                                if (next.ruleCompleted && !before.ruleCompleted) { currentCoroutineContext().ensureActive(); onRuleCompleted(before.event) }
                                next
                            }
                            RuleDebugPhase.NEXT_RULE -> {
                                if (before.conditionsFulfilled == true && !before.ruleCompleted) onRuleCompleted(before.event)
                                if (before.ruleIndex + 1 < drafts.size) before.forRule(before.ruleIndex + 1)
                                else {
                                    onRoundBoundary()
                                    val active = drafts.any { eligibility(it) !in setOf(RuleDebugSkipReason.DISABLED, RuleDebugSkipReason.LIMIT) }
                                    val nextScene = !active && onSceneRoundCompleted()
                                    before.copy(phase = if (active || nextScene) RuleDebugPhase.ROUND_COMPLETED else RuleDebugPhase.COMPLETED,
                                        pendingSceneRound = nextScene)
                                }
                            }
                            RuleDebugPhase.ROUND_COMPLETED -> {
                                newRound = true
                                if (before.pendingSceneRound) startNextSceneRound()
                                before.forRule(0).copy(round = (before.round + 1).coerceAtLeast(before.round), results = emptyList(),
                                    sceneRound = if (before.pendingSceneRound) (before.sceneRound + 1).coerceAtLeast(before.sceneRound) else before.sceneRound)
                            }
                            else -> before
                        }
                    }
                    synchronized(this@RuleDebugSession) {
                        stepJob = work
                        if (generation != stepGeneration || state.value.phase == RuleDebugPhase.STOPPED) work.cancel()
                    }
                    try { work.await() }
                    finally { synchronized(this@RuleDebugSession) { stepJob = null } }
                }
                synchronized(this) {
                    if (generation == stepGeneration && state.value.phase != RuleDebugPhase.STOPPED) {
                        val result = RuleDebugResult(after.event, after.conditions, after.conditionsFulfilled, after.skipReason, after.history)
                        val results = if (after.phase in setOf(RuleDebugPhase.ACTIONS, RuleDebugPhase.GROUP_CONDITION, RuleDebugPhase.NEXT_RULE,
                                RuleDebugPhase.COMPLETED, RuleDebugPhase.ROUND_COMPLETED) && (after.conditionsFulfilled != null || after.skipReason != null))
                            after.results.filterNot { it.event.id == after.event.id } + result else after.results
                        mutableState.value = after.copy(busy = false, results = results)
                    }
                }
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                synchronized(this) {
                    if (generation == stepGeneration && state.value.phase != RuleDebugPhase.STOPPED)
                        mutableState.value = state.value.copy(busy = false)
                }
            } catch (failure: Exception) {
                synchronized(this) {
                    if (generation == stepGeneration && state.value.phase != RuleDebugPhase.STOPPED) {
                        val message = failure.message ?: failure.javaClass.simpleName
                        mutableState.value = before.copy(busy = false, error = message,
                            history = before.history.filterNot { it.action.id == before.currentAction?.id } + listOfNotNull(before.currentAction
                                ?.takeIf { before.phase == RuleDebugPhase.ACTIONS }
                                ?.let { RuleDebugActionResult(it, before.repetition, message) }))
                    }
                }
            }
        }
    }

    private fun RuleDebugState.forRule(index: Int) = RuleDebugState(drafts[index], initialized = true,
        mode = mode, ruleIndex = index, ruleCount = drafts.size, round = round, results = results,
        sceneRound = sceneRound, sceneRoundCount = sceneRoundCount)

    private fun finishAction(before: RuleDebugState, repeat: Boolean): RuleDebugState {
        if (repeat) return before.copy(repetition = (before.repetition + 1).coerceAtLeast(before.repetition))
        if (before.branchSelection != null && before.branchIndex >= 0) {
            val group = before.event.actions[before.actionIndex] as ConditionalActionGroup
            val children = if (before.branchSelection) group.thenActions else group.elseActions
            if (before.branchIndex + 1 < children.size) return before.copy(branchIndex = before.branchIndex + 1,
                repetition = pendingRepetition(children[before.branchIndex + 1], before.history))
        }
        val nextIndex = before.actionIndex + 1
        if (nextIndex < before.event.actions.size) return before.copy(actionIndex = nextIndex, branchSelection = null, branchIndex = -1,
            repetition = pendingRepetition(before.event.actions[nextIndex], before.history))
        val repetition = before.event.actionGroupRepetition
        if (before.completionPhase == null) {
            if (repetition.mode == ActionGroupRepeatMode.COUNT && before.groupIteration < repetition.count)
                return before.copy(actionIndex = 0, branchSelection = null, branchIndex = -1, repetition = 1, groupIteration = before.groupIteration + 1)
            if (repetition.mode == ActionGroupRepeatMode.UNTIL)
                return before.copy(actionIndex = nextIndex, branchSelection = null, branchIndex = -1, repetition = 1,
                    groupIteration = (before.groupIteration + 1).coerceAtLeast(before.groupIteration), phase = RuleDebugPhase.GROUP_CONDITION)
        }
        val completed = before.mode == RuleDebugMode.SEQUENCE
        return before.copy(actionIndex = nextIndex, branchSelection = null, branchIndex = -1, repetition = 1,
            ruleCompleted = before.ruleCompleted || completed, completionPhase = null,
            phase = before.completionPhase ?: if (completed) RuleDebugPhase.NEXT_RULE else RuleDebugPhase.COMPLETED)
    }

    private fun pendingRepetition(action: Action?, history: List<RuleDebugActionResult>): Long {
        if (action !is RepeatableGesture) return 1
        val previous = history.lastOrNull { it.action.id == action.id &&
            it.action.copyBase(priority = 0) == action.copyBase(priority = 0) } ?: return 1
        if (!action.isRepeatInfinite && previous.error == null && previous.repetition >= action.repeatCount) return 1
        return previous.repetition + if (previous.error == null) 1 else 0
    }
}
