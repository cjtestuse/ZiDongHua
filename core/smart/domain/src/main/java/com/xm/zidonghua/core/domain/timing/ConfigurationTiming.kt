package com.xm.zidonghua.core.domain.timing

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.ext.counterReadNames
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import java.security.MessageDigest
import android.graphics.Point
import android.graphics.Rect
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition

typealias TimingScene = com.xm.zidonghua.core.domain.model.scenario.ScenarioConfiguration

/** Immutable input assembled on a worker; the current draft takes precedence over stored scenes. */
data class ConfigurationTimingSnapshot(val root: Identifier, val scenes: Map<Identifier, TimingScene>) {
    val revision: String by lazy { timingDigest(root, scenes.toSortedMap(compareBy { it.toString() })) }
}

data class TimingBranch(val actionId: Identifier, val otherwise: Boolean)
data class TimingPlace(
    val sceneId: Identifier,
    val ruleId: Identifier,
    val actionId: Identifier? = null,
    val branch: TimingBranch? = null,
    /** Call sites from the root to this location; no user content is used as an identifier. */
    val calls: List<TimingCall> = emptyList(),
)
data class TimingCall(val sceneId: Identifier, val ruleId: Identifier, val actionId: Identifier, val branch: TimingBranch? = null)

enum class TimingReason {
    SCENE_ROUND_MISSING_WAIT, SCENE_ROUND_MAY_NOT_END,
    MISSING_WAIT, RULE_CONDITION_MAY_SKIP, CONDITION_MAY_PASS_IMMEDIATELY, WAIT_CAN_TIMEOUT,
    STALE_POSITION, FIXED_BUFFER, SCREEN_GATE, NAVIGATION_BARRIER, CONTINUOUS,
    INVALID_REFERENCE, RECURSIVE_CALL, INCOMPLETE_CONFIGURATION, ANALYSIS_LIMIT, STALE_FRAME,
}
enum class TimingLevel { SUGGESTION, REVIEW, CONFIGURATION, INFORMATION }
enum class TimingInsert { BEFORE_ACTION, AFTER_SOURCE, NONE }

data class TimingFinding(
    val key: String,
    val target: TimingPlace,
    val sources: List<TimingPlace>,
    val reason: TimingReason,
    val level: TimingLevel,
    val insert: TimingInsert = TimingInsert.NONE,
    val durationMs: Long = 0,
    val suggestedConditions: ConditionSet? = null,
) {
    val requiresReview get() = level != TimingLevel.INFORMATION
}

data class ConfigurationTimingReport(
    val revision: String,
    val findings: List<TimingFinding>,
    val complete: Boolean,
    val visitedNodes: Int,
) {
    val pending get() = findings.filter { it.requiresReview }
}

/** Strong content identity for a review decision. Only the digest may be stored, never the source text. */
fun timingDigest(vararg values: Any?): String {
    val digest = MessageDigest.getInstance("SHA-256")
    values.forEach { value -> digest.update(value.toString().toByteArray(Charsets.UTF_8)); digest.update(0) }
    val alphabet = "0123456789abcdef"
    return buildString(64) { digest.digest().forEach { byte -> val n = byte.toInt() and 255
        append(alphabet[n ushr 4]); append(alphabet[n and 15]) } }
}

fun TimingScene.frozen(): TimingScene = copy(
    scenario = scenario.copy(stats = null, eventCount = rules.size),
    rules = rules.map { it.copy(actions = it.actions.map { action -> action.timingCopy() },
        conditions = it.conditions.map { condition -> condition.timingCopy() },
        actionGroupRepetition = it.actionGroupRepetition.copy(endConditions = it.actionGroupRepetition.endConditions.timingCopy())) },
    counters = counters.toList(),
)

private fun Condition.timingCopy(): Condition = when (this) {
    is ScreenCondition.Image -> copy(area = Rect(area), detectionArea = detectionArea?.let(::Rect))
    is ScreenCondition.Text -> copy(detectionArea = Rect(detectionArea))
    is ScreenCondition.Number -> copy(detectionArea = Rect(detectionArea))
    is ScreenCondition.Color -> copy(detectionArea = Rect(detectionArea))
    else -> copyWithNewId(eventId)
}
private fun ConditionSet.timingCopy() = copy(conditions = conditions.map { it.timingCopy() })
private fun Action.timingCopy(): Action = when (this) {
    is Click -> copy(position = position?.let(::Point), clickOffset = clickOffset?.let(::Point))
    is Swipe -> copy(from = from?.let(::Point), to = to?.let(::Point))
    is WaitCondition -> copy(conditionSet = conditionSet.timingCopy())
    is ConditionalActionGroup -> copy(conditionSet = conditionSet.timingCopy(), thenActions = thenActions.map { it.timingCopy() }, elseActions = elseActions.map { it.timingCopy() })
    is ToggleEvent -> copy(eventToggles = eventToggles.toList())
    is Intent -> copy(extras = extras?.toList())
    else -> copyBase()
}

/** Stable addressing for fixes, including an action in either supported conditional branch. */
fun TimingScene.actionAt(place: TimingPlace): Action? {
    val rule = rules.firstOrNull { it.id == place.ruleId } ?: return null
    val actions = place.branch?.let { branch ->
        (rule.actions.firstOrNull { it.id == branch.actionId } as? ConditionalActionGroup)?.let {
            if (branch.otherwise) it.elseActions else it.thenActions
        }
    } ?: rule.actions
    return actions.firstOrNull { it.id == place.actionId }
}

/** Reanalysis and revision validation belong to the caller. The edit itself never changes a different path. */
fun TimingScene.withTimingGuard(place: TimingPlace, guard: Action, after: Boolean): TimingScene? {
    if (guard !is Pause && guard !is WaitCondition || !guard.isComplete() || guard.eventId != place.ruleId) return null
    if (guard is WaitCondition && guard.conditionSet.conditions.flatMap { it.counterReadNames() }.any { name -> counters.none { it.counterName == name } }) return null
    val rule = rules.firstOrNull { it.id == place.ruleId } ?: return null
    fun all(actions: List<Action>): List<Action> = actions.flatMap {
        listOf(it) + if (it is ConditionalActionGroup) all(it.thenActions + it.elseActions) else emptyList()
    }
    if (rules.any { all(it.actions).any { item -> item.id == guard.id } }) return null
    fun insert(actions: List<Action>): List<Action>? {
        val index = actions.indexOfFirst { it.id == place.actionId }.takeIf { it >= 0 } ?: return null
        return actions.toMutableList().apply { add(index + if (after) 1 else 0, guard) }
            .mapIndexed { priority, action -> action.copyBase(priority = priority) }
    }
    val actions = if (place.branch == null) insert(rule.actions) ?: return null else {
        val branch = place.branch
        val group = rule.actions.firstOrNull { it.id == branch.actionId } as? ConditionalActionGroup ?: return null
        val edited = if (branch.otherwise) group.copy(elseActions = insert(group.elseActions) ?: return null)
            else group.copy(thenActions = insert(group.thenActions) ?: return null)
        rule.actions.map { if (it.id == group.id) edited else it }
    }
    return copy(rules = rules.map { if (it.id == rule.id) it.copy(actions = actions) else it })
}
