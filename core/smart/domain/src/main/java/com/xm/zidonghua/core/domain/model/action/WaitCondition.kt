package com.xm.zidonghua.core.domain.model.action

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.ConditionSet

enum class WaitTimeoutBehavior { STOP, CONTINUE }

data class WaitCondition(
    override val id: Identifier,
    override val eventId: Identifier,
    override val name: String? = null,
    override var priority: Int = 0,
    val conditionSet: ConditionSet = ConditionSet(),
    val timeoutMs: Long = 30_000,
    val checkIntervalMs: Long = 250,
    val onTimeout: WaitTimeoutBehavior = WaitTimeoutBehavior.STOP,
) : Action() {
    override fun isComplete() = super.isComplete() && conditionSet.isComplete() &&
        timeoutMs in 1..86_400_000 && checkIntervalMs in 50..60_000
    override fun hashCodeNoIds() = listOf(name, conditionSet.operator, conditionSet.conditions.map { it.hashCodeNoIds() }, timeoutMs, checkIntervalMs, onTimeout).hashCode()
    override fun deepCopy() = copy(conditionSet = conditionSet.forEvent(eventId))
}
