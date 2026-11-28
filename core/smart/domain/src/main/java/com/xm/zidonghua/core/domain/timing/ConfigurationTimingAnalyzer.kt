package com.xm.zidonghua.core.domain.timing

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.base.timing.ExecutionTiming
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.*
import kotlin.math.max
import kotlin.math.min

/**
 * Bounded abstract execution of the configuration, without dispatching input or examining user pixels.
 * Each rule is a control-flow node with admission/skip edges; joins retain every possible pending UI source.
 * Round and UNTIL back edges converge to a fixed point. Numeric widening is reported, never labelled safe.
 */
class ConfigurationTimingAnalyzer(private val maxNodes: Int = 20_000, private val maxIterations: Int = 64) {
    private enum class Truth { YES, NO, MAYBE }
    private data class Range(val low: Double, val high: Double = low) {
        fun join(other: Range) = Range(min(low, other.low), max(high, other.high))
        companion object { val UNKNOWN = Range(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY) }
    }
    private data class RuleKey(val scene: Identifier, val rule: Identifier, val calls: List<TimingCall>)
    private data class Pending(val source: TimingPlace, val buffer: Long = 0,
        val guard: TimingReason? = null, val done: Set<RuleKey> = emptySet(), val navigation: Boolean = false, val cooldown: Long = 0, val crossRound: Boolean = false) {
        fun join(other: Pending) = copy(buffer = min(buffer, other.buffer),
            guard = guard.takeIf { it == other.guard }, done = done intersect other.done,
            navigation = navigation && other.navigation, cooldown = min(cooldown, other.cooldown), crossRound = crossRound || other.crossRound)
        val protected get() = buffer > 0 || guard != null
    }
    private data class State(
        val pending: Map<TimingPlace, Pending> = emptyMap(),
        val enabled: Map<Identifier, Truth> = emptyMap(),
        val remaining: Map<Identifier, Range> = emptyMap(),
        val counters: Map<String, Range> = emptyMap(),
        val done: Set<RuleKey> = emptySet(),
        val elapsed: Long = 0,
        val bindingValid: Boolean = false,
        val changed: Boolean = false,
        val frameDirty: Boolean = false,
    ) {
        fun join(other: State): State {
            val sources = pending.keys + other.pending.keys
            return copy(pending = sources.associateWith { key ->
                pending[key]?.let { left -> other.pending[key]?.let(left::join) ?: left } ?: other.pending.getValue(key)
            }, enabled = (enabled.keys + other.enabled.keys).associateWith { id ->
                enabled[id].takeIf { it == other.enabled[id] } ?: Truth.MAYBE
            }, remaining = (remaining.keys + other.remaining.keys).associateWith { id ->
                (remaining[id] ?: Range.UNKNOWN).join(other.remaining[id] ?: Range.UNKNOWN)
            }, counters = (counters.keys + other.counters.keys).associateWith { name ->
                (counters[name] ?: Range.UNKNOWN).join(other.counters[name] ?: Range.UNKNOWN)
            }, done = done intersect other.done, elapsed = min(elapsed, other.elapsed),
                bindingValid = bindingValid && other.bindingValid, changed = changed || other.changed,
                frameDirty = frameDirty || other.frameDirty)
        }
        fun buffer(ms: Long, guard: TimingReason? = null) = copy(
            pending = pending.mapValues { (_, value) -> value.copy(buffer = (value.buffer + ms.coerceIn(0,86_400_000)).coerceAtMost(86_400_000),
                guard = guard ?: value.guard, navigation = if (guard == TimingReason.NAVIGATION_BARRIER) false else value.navigation) },
            elapsed = (elapsed + ms.coerceIn(0,86_400_000)).coerceAtMost(86_400_000))
    }

    private lateinit var snapshot: ConfigurationTimingSnapshot
    private val findings = linkedMapOf<Pair<TimingPlace, TimingReason>, TimingFinding>()
    private var nodes = 0
    private var complete = true
    private var cancelled: () -> Boolean = { false }
    private fun join(left: State?, right: State?) = if (left == null) right else if (right == null) left else left.join(right)

    fun analyze(input: ConfigurationTimingSnapshot, isCancelled: () -> Boolean = { false }): ConfigurationTimingReport {
        snapshot = input; findings.clear(); nodes = 0; complete = true; cancelled = isCancelled
        scene(input.root, State(), emptyList(), emptyList())
        // Fingerprint each rule once; serializing an entire long rule per finding is quadratic.
        val sceneKeys = snapshot.scenes.mapValues { timingDigest(it.value.scenario, it.value.counters) }
        val ruleKeys = snapshot.scenes.flatMap { (id, config) -> config.rules.map { (id to it.id) to timingDigest(it) } }.toMap()
        val actionKeys = snapshot.scenes.flatMap { (id, config) -> config.rules.flatMap { rule ->
            rule.actions.map { Triple(id, rule.id, it.id) to timingDigest(it) }
        } }.toMap()
        val result = findings.values.map { finding ->
            val involved = (finding.sources + finding.target).distinct().map { place ->
                listOf(place, sceneKeys[place.sceneId], ruleKeys[place.sceneId to place.ruleId],
                    place.calls.map { call -> actionKeys[Triple(call.sceneId, call.ruleId, call.actionId)] })
            }
            finding.copy(key = timingDigest(finding.target, finding.reason, involved))
        }
        return ConfigurationTimingReport(input.revision, result, complete, nodes)
    }

    private fun visit(place: TimingPlace): Boolean {
        if (Thread.currentThread().isInterrupted || cancelled()) throw java.util.concurrent.CancellationException()
        if (++nodes <= maxNodes) return true
        limit(place); return false
    }
    private fun limit(place: TimingPlace) {
        complete = false
        emit(place, emptyList(), TimingReason.ANALYSIS_LIMIT, TimingLevel.CONFIGURATION)
    }
    private fun emit(target: TimingPlace, sources: Collection<TimingPlace>, reason: TimingReason, level: TimingLevel,
        insert: TimingInsert = TimingInsert.NONE, duration: Long = 0, conditions: ConditionSet? = null) {
        val key = target to reason
        val previous = findings[key]
        findings[key] = TimingFinding("", target, (previous?.sources.orEmpty() + sources).distinct(), reason, level,
            insert, if (previous == null) duration else min(previous.durationMs, duration), conditions)
    }
    private fun risks(state: State, target: RuleKey) = state.pending.values.filter { !it.protected && target !in it.done }
    private fun read(state: State, place: TimingPlace, rule: RuleEvent) {
        val incoming = state.pending.values.filter { RuleKey(place.sceneId, rule.id, place.calls) !in it.done }
        val exposed = incoming.filterNot { it.protected }
        if (exposed.isNotEmpty()) emit(place, exposed.map { it.source },
            if (exposed.any { it.crossRound }) TimingReason.SCENE_ROUND_MISSING_WAIT else TimingReason.MISSING_WAIT,
            TimingLevel.SUGGESTION, TimingInsert.BEFORE_ACTION)
        else if (incoming.isNotEmpty()) {
            val reason = if (incoming.all { it.guard == TimingReason.SCREEN_GATE }) TimingReason.SCREEN_GATE
                else if (incoming.all { it.guard == TimingReason.NAVIGATION_BARRIER }) TimingReason.NAVIGATION_BARRIER else TimingReason.FIXED_BUFFER
            emit(place, incoming.map { it.source }, reason, TimingLevel.INFORMATION,
                duration = incoming.minOf { it.buffer })
        }
    }

    private fun scene(id: Identifier, incoming: State, calls: List<TimingCall>, stack: List<Identifier>): State? {
        val config = snapshot.scenes[id]
        val location = calls.lastOrNull()?.let { TimingPlace(it.sceneId, it.ruleId, it.actionId, it.branch, calls = calls.dropLast(1)) }
            ?: TimingPlace(id, Identifier(databaseId = -1L))
        if (id in stack || stack.size >= ExecutionTiming.MAX_SCENE_CALL_DEPTH) {
            emit(location, emptyList(), TimingReason.RECURSIVE_CALL, TimingLevel.CONFIGURATION); return null
        }
        if (config == null) { emit(location, emptyList(), TimingReason.INVALID_REFERENCE, TimingLevel.CONFIGURATION); return null }
        val rules = config.rules.sortedBy { it.priority }
        if (rules.isEmpty() || !config.scenario.isExecutionLimitValid() || calls.isNotEmpty() && rules.any { !it.isComplete() }) {
            emit(location, emptyList(), TimingReason.INCOMPLETE_CONFIGURATION, TimingLevel.CONFIGURATION); return null
        }
        if ((config.scenario.isExecutionInfinite || config.scenario.executionCount > 1) && rules.none { it.enabledOnStart }) {
            emit(location, emptyList(), TimingReason.INCOMPLETE_CONFIGURATION, TimingLevel.CONFIGURATION); return incoming
        }
        var current = incoming
        for (round in 0 until maxIterations) {
            val next = sceneRound(config, current, calls, stack, first = round == 0) ?: return null
            if (!config.scenario.isExecutionInfinite && round + 1 >= config.scenario.executionCount) return next
            val edge = next.copy(pending = next.pending.mapValues { (_, pending) -> pending.copy(crossRound = true, cooldown = 0) })
            // Every cycle boundary is checked. Exact short loops preserve counter-dependent paths;
            // a stable abstract state represents all further repetitions without unrolling user counts.
            if (round > 0 && edge.copy(elapsed = 0) == current.copy(elapsed = 0)) return if (config.scenario.isExecutionInfinite) null else next
            current = if (round >= 7) widen(current, current.join(edge), location) else edge
        }
        limit(location)
        return if (config.scenario.isExecutionInfinite) null else current
    }

    private fun sceneRound(config: TimingScene, incoming: State, calls: List<TimingCall>, stack: List<Identifier>, first: Boolean): State? {
        val id = config.scenario.id
        val rules = config.rules.sortedBy { it.priority }
        var entry = incoming.copy(enabled = rules.associate { it.id to if (it.enabledOnStart) Truth.YES else Truth.NO },
            remaining = rules.associate { it.id to Range(if (it.isRepeatInfinite) Double.POSITIVE_INFINITY else it.repeatCount.toDouble()) },
            counters = if (first) config.counters.associate { it.counterName to Range(it.defaultValue) } else incoming.counters,
            pending = incoming.pending.mapValues { (_, p) -> p.copy(done = p.done.filterNot { it.scene == id && it.calls == calls }.toSet(), cooldown = if (first) p.cooldown else 0) },
            done = incoming.done.filterNot { it.scene == id && it.calls == calls }.toSet(), changed = false, bindingValid = false, frameDirty = false)
        var exits: State? = null
        for (iteration in 0 until maxIterations) {
            var current: State? = entry
            for (rule in rules) {
                val state = current ?: break
                val place = TimingPlace(id, rule.id, calls = calls)
                if (!visit(place)) return exits
                val enabled = state.enabled[rule.id] ?: Truth.NO
                if (enabled == Truth.NO || (state.remaining[rule.id]?.high ?: 0.0) <= 0) continue
                if (!rule.isComplete()) {
                    emit(place, emptyList(), TimingReason.INCOMPLETE_CONFIGURATION, TimingLevel.CONFIGURATION)
                    continue
                }
                val gate = conditionTruth(ConditionSet(rule.conditions, rule.conditionOperator), state)
                if (gate == Truth.NO) continue
                val canSkip = enabled == Truth.MAYBE || gate == Truth.MAYBE || rule.cooldownMs > 0 ||
                    (state.remaining[rule.id]?.low ?: 0.0) <= 0
                val eligible = state.copy(pending = state.pending.filterValues { RuleKey(id, rule.id, calls) !in it.done })
                var admitted = eligible.copy(bindingValid = false)
                if (rule.conditions.any { it is ScreenCondition }) {
                    if (state.frameDirty) emit(place, state.pending.keys, TimingReason.STALE_FRAME, TimingLevel.REVIEW)
                    val exposed = risks(eligible, RuleKey(id, rule.id, calls))
                    if (exposed.isNotEmpty()) emit(place, exposed.map { it.source },
                        if (exposed.any { it.crossRound }) TimingReason.SCENE_ROUND_MISSING_WAIT else TimingReason.RULE_CONDITION_MAY_SKIP,
                        TimingLevel.REVIEW, TimingInsert.AFTER_SOURCE, conditions = ConditionSet(rule.conditions, rule.conditionOperator))
                    if (mustScreen(ConditionSet(rule.conditions, rule.conditionOperator))) admitted = admitted.buffer(0, TimingReason.SCREEN_GATE)
                    admitted = admitted.copy(bindingValid = !state.frameDirty && mustScreen(ConditionSet(rule.conditions, rule.conditionOperator)))
                }
                if (rule.cooldownMs > 0) admitted = admitted.copy(pending = admitted.pending.mapValues { (_, p) ->
                    if (p.source.sceneId == id && p.source.ruleId == rule.id && p.source.calls == calls)
                        p.copy(buffer = max(p.buffer, p.cooldown)) else p
                })
                var executed = repeatGroup(config, rule, admitted, calls, stack + id)
                if (executed != null) {
                    val left = executed.remaining[rule.id] ?: Range(1.0)
                    val remaining = Range((left.low - 1).coerceAtLeast(0.0), (left.high - 1).coerceAtLeast(0.0))
                    val oneShot = !rule.isRepeatInfinite && rule.repeatCount == 1 || rule.conditions.isNotEmpty() && rule.conditions.all {
                        it is TriggerCondition.OnTimerReached && !it.isScheduled && !it.restartWhenReached
                    }
                    if (rule.isRepeatInfinite && !oneShot && executed.enabled[rule.id] != Truth.NO &&
                        (listOf(id) + stack).any { sceneId -> snapshot.scenes[sceneId]?.scenario?.let {
                            it.isExecutionInfinite || it.executionCount > 1 } == true })
                        emit(place, emptyList(), TimingReason.SCENE_ROUND_MAY_NOT_END, TimingLevel.REVIEW)
                    val done = RuleKey(id, rule.id, calls)
                    executed = executed.copy(remaining = executed.remaining + (rule.id to remaining),
                        enabled = if (remaining.high <= 0 || oneShot) executed.enabled + (rule.id to Truth.NO) else executed.enabled,
                        done = if (oneShot) executed.done + done else executed.done,
                        pending = executed.pending.mapValues { (_, p) -> p.copy(
                            done = if (oneShot) p.done + done else p.done,
                            cooldown = if (p.source.sceneId == id && p.source.ruleId == rule.id && p.source.calls == calls)
                                if (remaining.high > 0 && !oneShot && executed.enabled[rule.id] == Truth.YES) rule.cooldownMs else 0
                                else p.cooldown) },
                        frameDirty = if (rule.keepDetecting) executed.frameDirty else false)
                }
                current = if (canSkip) join(state, executed) else executed
            }
            val end = current ?: return exits
            val active = rules.filter { (end.remaining[it.id]?.high ?: 0.0) > 0 && end.enabled[it.id] != Truth.NO }
            val canFinish = active.none { end.enabled[it.id] == Truth.YES && (end.remaining[it.id]?.low ?: 0.0) > 0 }
            if (canFinish || active.isEmpty()) exits = join(exits, end)
            if (active.isEmpty()) return exits
            val next = entry.join(end)
            if (next == entry) return exits
            entry = if (iteration >= 3) widen(entry, next, TimingPlace(id, rules.first().id, calls = calls)) else next
        }
        limit(TimingPlace(id, rules.first().id, calls = calls)); return exits
    }

    private fun repeatGroup(config: TimingScene, rule: RuleEvent, state: State, calls: List<TimingCall>, stack: List<Identifier>): State? {
        val repetition = rule.actionGroupRepetition
        if (repetition.mode == ActionGroupRepeatMode.ONCE) return actions(config, rule, rule.actions, state, calls, stack)
        var current = state
        var exits: State? = null
        val until = repetition.mode == ActionGroupRepeatMode.UNTIL
        for (iteration in 0 until maxIterations) {
            if (!until && iteration >= repetition.count) return current
            if (until) {
                val truth = conditionTruth(repetition.endConditions, current)
                if (truth != Truth.NO) exits = join(exits,
                    if (mustScreen(repetition.endConditions)) current.buffer(0, TimingReason.SCREEN_GATE) else current)
                if (truth == Truth.YES) return exits
            }
            val next = actions(config, rule, rule.actions, current, calls, stack) ?: return exits
            val delayed = if (until) next.buffer(repetition.checkIntervalMs) else next
            if (delayed == current) return if (until) exits else delayed
            // Small finite loops retain exact counter values. Larger loops use a widening join and report uncertainty.
            if (iteration >= 7) {
                val widened = widen(current, current.join(delayed), TimingPlace(config.scenario.id, rule.id, calls = calls))
                if (widened == current) return if (until) exits else widened
                current = widened
            } else current = delayed
        }
        limit(TimingPlace(config.scenario.id, rule.id, calls = calls)); return join(exits, current)
    }

    private fun actions(config: TimingScene, rule: RuleEvent, actions: List<Action>, incoming: State,
        calls: List<TimingCall>, stack: List<Identifier>, branch: TimingBranch? = null): State? {
        var current = incoming
        for (action in actions) {
            val place = TimingPlace(config.scenario.id, rule.id, action.id, branch, calls)
            if (!visit(place)) return null
            if (!action.isComplete()) { emit(place, emptyList(), TimingReason.INCOMPLETE_CONFIGURATION, TimingLevel.CONFIGURATION); return null }
            if (current.pending.values.any { it.navigation }) current = current.buffer(0, TimingReason.NAVIGATION_BARRIER)
            when (action) {
                is Pause -> {
                    val duration = (checkNotNull(action.pauseDuration) - if (rule.isActionRandomizationEnabled(config.scenario.randomize)) ExecutionTiming.DURATION_RANDOMIZATION_OFFSET_MS else 0).coerceAtLeast(0)
                    current = current.buffer(duration)
                }
                is WaitCondition -> {
                    val pending = risks(current, RuleKey(place.sceneId, rule.id, calls))
                    val screen = mustScreen(action.conditionSet)
                    val minWait = minimumTimerWait(action.conditionSet)
                    if (action.onTimeout == WaitTimeoutBehavior.CONTINUE && pending.isNotEmpty()) emit(place,
                        pending.map { it.source }, TimingReason.WAIT_CAN_TIMEOUT, TimingLevel.REVIEW)
                    if (!screen && minWait == 0L && pending.isNotEmpty()) emit(place, pending.map { it.source },
                        TimingReason.CONDITION_MAY_PASS_IMMEDIATELY, TimingLevel.REVIEW)
                    if (screen && action.onTimeout == WaitTimeoutBehavior.STOP) current = current.buffer(0, TimingReason.SCREEN_GATE)
                    else if (minWait > 0) current = current.buffer(min(minWait, action.timeoutMs))
                    if (conditionTruth(action.conditionSet, current) == Truth.NO && action.onTimeout == WaitTimeoutBehavior.STOP &&
                        action.conditionSet.conditions.all { it is TriggerCondition.OnCounterCountReached }) return null
                }
                is ChangeCounter -> {
                    val old = current.counters[action.counterName]
                    if (old != null) {
                        val operand = when (val value = action.operationValue) {
                            is CounterOperationValue.Number -> Range(value.value)
                            is CounterOperationValue.Counter -> current.counters[value.value] ?: Range(0.0)
                        }
                        val changed = when (action.operation) {
                            ChangeCounter.OperationType.SET -> operand
                            ChangeCounter.OperationType.ADD -> Range(old.low + operand.low, old.high + operand.high)
                            ChangeCounter.OperationType.MINUS -> Range(old.low - operand.high, old.high - operand.low)
                        }
                        current = current.copy(counters = current.counters + (action.counterName to changed))
                    }
                }
                is ToggleEvent -> {
                    val updates = if (action.toggleAll) current.enabled.keys.associateWith { action.toggleAllType }
                        else action.eventToggles.mapNotNull { toggle -> toggle.targetEventId?.let { it to toggle.toggleType } }.toMap()
                    val enabled = current.enabled.mapValues { (id, value) -> when (updates[id]) {
                        ToggleEvent.ToggleType.ENABLE -> Truth.YES; ToggleEvent.ToggleType.DISABLE -> Truth.NO
                        ToggleEvent.ToggleType.TOGGLE -> when (value) { Truth.YES -> Truth.NO; Truth.NO -> Truth.YES; Truth.MAYBE -> Truth.MAYBE }
                        null -> value
                    } }
                    val reset = enabled.keys.filter { updates[it] != null && (current.enabled[it] != Truth.YES || enabled[it] != Truth.YES) }.toSet()
                    fun Set<RuleKey>.withoutReset() = filterNot { it.scene == config.scenario.id && it.calls == calls && it.rule in reset }.toSet()
                    current = current.copy(enabled = enabled,
                        done = current.done.withoutReset(),
                        pending = current.pending.mapValues { (_, p) -> p.copy(done = p.done.withoutReset(), cooldown = if (p.source.sceneId == config.scenario.id && p.source.ruleId in reset && p.source.calls == calls) 0 else p.cooldown) })
                }
                is Notification -> Unit
                is ConditionalActionGroup -> {
                    if (action.conditionSet.conditions.any { it is ScreenCondition }) read(current, place, rule)
                    val truth = conditionTruth(action.conditionSet, current)
                    val yes = if (truth != Truth.NO) actions(config, rule, action.thenActions,
                        current.copy(bindingValid = mustScreen(action.conditionSet)), calls, stack,
                        TimingBranch(action.id, false)) else null
                    val no = if (truth != Truth.YES) actions(config, rule, action.elseActions,
                        current.copy(bindingValid = false), calls, stack, TimingBranch(action.id, true)) else null
                    current = join(yes, no) ?: return null
                }
                is RunScene -> {
                    val target = action.targetScenarioId
                    if (target == null) { emit(place, emptyList(), TimingReason.INVALID_REFERENCE, TimingLevel.CONFIGURATION); return null }
                    val child = scene(target, current, calls + TimingCall(place.sceneId, rule.id, action.id, branch), stack) ?: return null
                    current = current.copy(pending = child.pending, elapsed = child.elapsed,
                        bindingValid = current.bindingValid && !child.changed, changed = current.changed || child.changed,
                        frameDirty = current.frameDirty || child.changed)
                }
                is Click, is Swipe, is Touch, is SetText, is SystemAction, is Intent -> {
                    if (action is Click && action.positionType == Click.PositionType.ON_DETECTED_CONDITION && !current.bindingValid)
                        emit(place, current.pending.keys, TimingReason.STALE_POSITION, TimingLevel.REVIEW)
                    // Launching another app or opening Home/Recents does not consume the current
                    // screen contents. Back, gestures and text entry can depend on that contents.
                    if (action !is Intent && !(action is SystemAction && action.type != SystemAction.Type.BACK)) read(current, place, rule)
                    val duration = when (action) {
                        is RepeatableGesture -> action.repeatDelayMs
                        is Intent -> if (action.isBroadcast) ExecutionTiming.BROADCAST_BUFFER_MS else ExecutionTiming.ACTIVITY_START_BUFFER_MS
                        else -> 0L
                    }
                    val done = current.done + current.pending.values.flatMap { it.done }
                    val pending = Pending(place, duration, guard = if (action is Intent && !action.isBroadcast) TimingReason.NAVIGATION_BARRIER else null, navigation = action is SystemAction, done = done)
                    current = current.copy(pending = mapOf(place to pending), bindingValid = false, changed = true, frameDirty = true,
                        elapsed = (current.elapsed + duration).coerceAtMost(86_400_000))
                    if ((action as? RepeatableGesture)?.isRepeatInfinite == true) return null
                }
            }
        }
        return current
    }

    private fun mustScreen(set: ConditionSet) = set.conditions.isNotEmpty() &&
        if (set.operator == AND) set.conditions.any { it is ScreenCondition } else set.conditions.all { it is ScreenCondition }
    private fun minimumTimerWait(set: ConditionSet): Long {
        val values = set.conditions.map { (it as? TriggerCondition.OnTimerReached)?.takeUnless { it.isScheduled }?.durationMs ?: 0 }
        return if (set.operator == AND) values.maxOrNull() ?: 0 else values.minOrNull() ?: 0
    }
    private fun conditionTruth(set: ConditionSet, state: State): Truth {
        if (set.conditions.isEmpty()) return Truth.YES
        val values = set.conditions.map { condition -> when (condition) {
            is TriggerCondition.OnCounterCountReached -> {
                val left = state.counters[condition.counterName] ?: return@map Truth.NO
                val right = when (val value = condition.counterValue) {
                    is CounterOperationValue.Number -> Range(value.value)
                    is CounterOperationValue.Counter -> state.counters[value.value] ?: return@map Truth.NO
                }
                when (condition.comparisonOperation) {
                    ComparisonOperation.EQUALS -> if (left.low == left.high && left == right) Truth.YES else if (left.high < right.low || left.low > right.high) Truth.NO else Truth.MAYBE
                    ComparisonOperation.GREATER -> if (left.low > right.high) Truth.YES else if (left.high <= right.low) Truth.NO else Truth.MAYBE
                    ComparisonOperation.GREATER_OR_EQUALS -> if (left.low >= right.high) Truth.YES else if (left.high < right.low) Truth.NO else Truth.MAYBE
                    ComparisonOperation.LOWER -> if (left.high < right.low) Truth.YES else if (left.low >= right.high) Truth.NO else Truth.MAYBE
                    ComparisonOperation.LOWER_OR_EQUALS -> if (left.high <= right.low) Truth.YES else if (left.low > right.high) Truth.NO else Truth.MAYBE
                }
            }
            else -> Truth.MAYBE
        } }
        return if (set.operator == AND) when { Truth.NO in values -> Truth.NO; values.all { it == Truth.YES } -> Truth.YES; else -> Truth.MAYBE }
        else when { Truth.YES in values -> Truth.YES; values.all { it == Truth.NO } -> Truth.NO; else -> Truth.MAYBE }
    }
    private fun widen(previous: State, next: State, place: TimingPlace): State = next.copy(counters = next.counters.mapValues { (name, value) ->
        val old = previous.counters[name] ?: Range.UNKNOWN
        val widened = Range(if (value.low < old.low) Double.NEGATIVE_INFINITY else value.low,
            if (value.high > old.high) Double.POSITIVE_INFINITY else value.high)
        if (widened != value) limit(place)
        widened
    })
}
