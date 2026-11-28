package com.xm.zidonghua.core.domain.model.action

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.event.RuleEvent

/** Exactly one branch is evaluated once. Branches contain ordinary actions, never groups. */
data class ConditionalActionGroup(
    override val id: Identifier,
    override val eventId: Identifier,
    override val name: String? = null,
    override var priority: Int = 0,
    val conditionSet: ConditionSet = ConditionSet(),
    val thenActions: List<Action> = emptyList(),
    val elseActions: List<Action> = emptyList(),
) : Action() {
    override fun isComplete(): Boolean = super.isComplete() && conditionSet.isComplete() && thenActions.isNotEmpty() &&
        (thenActions + elseActions).none { it is ConditionalActionGroup } &&
        (thenActions + elseActions).map { it.id }.distinct().size == thenActions.size + elseActions.size &&
        thenActions.all { branchRule().isActionCompatible(it) } &&
        elseActions.all { it.isComplete() && (it !is Click || it.positionType == Click.PositionType.USER_SELECTED) }

    private fun branchRule() = RuleEvent(eventId, eventId, "branch", conditionSet.operator, conditions = conditionSet.conditions)
    override fun hashCodeNoIds() = listOf(name, conditionSet.operator, conditionSet.conditions.map { it.hashCodeNoIds() }, thenActions.map { it.hashCodeNoIds() }, elseActions.map { it.hashCodeNoIds() }).hashCode()
    override fun deepCopy() = copy(conditionSet = conditionSet.forEvent(eventId),
        thenActions = thenActions.map { it.deepCopy() }, elseActions = elseActions.map { it.deepCopy() })
}
