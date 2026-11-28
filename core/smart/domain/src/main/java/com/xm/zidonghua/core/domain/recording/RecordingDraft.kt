package com.xm.zidonghua.core.domain.recording

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.event.ActionGroupRepetition
import com.xm.zidonghua.core.domain.model.event.RuleEvent

/** A gap is anchored to the following item, so insertion does not drift after reordering. */
class StableInsertionGap(private val identifiers: () -> List<Identifier>, insertionIndex: Int) {
    private var previous = identifiers()
    private var before = previous.getOrNull(insertionIndex)
    init { require(insertionIndex in 0..previous.size) }
    fun index(): Int {
        val current = identifiers()
        val anchor = before
        if (anchor != null && anchor !in current) {
            val oldIndex = previous.indexOf(anchor)
            before = previous.drop((oldIndex + 1).coerceAtLeast(0)).firstOrNull { it in current }
        }
        previous = current
        return before?.let { current.indexOf(it).takeIf { index -> index >= 0 } } ?: current.size
    }
    fun select(index: Int) {
        val current = identifiers()
        require(index in 0..current.size)
        before = current.getOrNull(index); previous = current
    }
}

/** Both sinks modify only editor drafts. Neither saves a database nor starts automation. */
sealed class RecordingDestination {
    class Rules(
        val read: () -> List<RuleEvent>,
        val replace: (List<RuleEvent>) -> Unit,
        val newRule: () -> RuleEvent,
    ) : RecordingDestination()
    class Actions(
        val readRule: () -> RuleEvent,
        val replace: (List<Action>) -> Unit,
    ) : RecordingDestination()
}

class RecordingDraft(
    val destination: RecordingDestination,
    insertionIndex: Int,
    private val newActionId: () -> Identifier,
    private val pauseName: String,
    private val onClosed: (confirmed: Boolean) -> Unit = {},
) {
    private val initialRules = (destination as? RecordingDestination.Rules)?.read()?.map { it.copy(actions = it.actions.map { action -> action.deepCopy() }, conditions = it.conditions.map { c -> c.copyWithNewId(it.id) }) }
    private val initialActions = (destination as? RecordingDestination.Actions)?.readRule()?.actions?.map { it.deepCopy() }
    private var closed = false
    var insertedOperations = 0
        private set
    val gap = StableInsertionGap({ when (destination) {
        is RecordingDestination.Rules -> destination.read().map { it.id }
        is RecordingDestination.Actions -> destination.readRule().actions.map { it.id }
    } }, insertionIndex)
    val isRules get() = destination is RecordingDestination.Rules
    val itemCount get() = when (destination) {
        is RecordingDestination.Rules -> destination.read().size
        is RecordingDestination.Actions -> destination.readRule().actions.size
    }

    /** A completed operation (first DOWN to last UP) is one action, regardless of finger count. */
    fun insert(gapMs: Long?, createOperation: (RuleEvent) -> Action) {
        check(!closed) { "Recording session is closed" }
        require(gapMs == null || gapMs >= 0)
        val owner = when (destination) {
            is RecordingDestination.Rules -> destination.newRule().copy(conditions = emptyList(), enabledOnStart = true,
                repeatCount = 1, isRepeatInfinite = false, cooldownMs = 0, actionGroupRepetition = ActionGroupRepetition())
            is RecordingDestination.Actions -> destination.readRule()
        }
        val operation = createOperation(owner).copyBase(eventId = owner.id)
        require(operation.isComplete()) { "Incomplete recorded operation" }
        val additions = buildList {
            if (gapMs != null && gapMs > 0) add(Pause(newActionId(), owner.id, pauseName, 0, gapMs))
            add(operation)
        }
        val position = gap.index()
        when (destination) {
            is RecordingDestination.Rules -> {
                val rule = owner.copy(actions = additions.mapIndexed { index, action -> action.copyBase(priority = index) })
                require(rule.isComplete())
                val rules = destination.read().toMutableList().apply { add(position, rule) }
                destination.replace(rules.mapIndexed { index, item -> item.copy(priority = index) })
            }
            is RecordingDestination.Actions -> {
                val actions = destination.readRule().actions.toMutableList().apply { addAll(position, additions) }
                destination.replace(actions.mapIndexed { index, item -> item.copyBase(priority = index) })
            }
        }
        insertedOperations++
        gap.index()
    }

    /** Confirmation retains drafts; the enclosing scene editor still owns durable save. */
    fun confirm() { check(!closed); closed = true; onClosed(true) }
    fun cancel() {
        if (closed) return
        when (destination) {
            is RecordingDestination.Rules -> destination.replace(requireNotNull(initialRules))
            is RecordingDestination.Actions -> destination.replace(requireNotNull(initialActions))
        }
        closed = true
        onClosed(false)
    }
}
