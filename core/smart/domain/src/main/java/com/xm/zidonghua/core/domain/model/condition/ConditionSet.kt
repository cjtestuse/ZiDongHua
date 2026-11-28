package com.xm.zidonghua.core.domain.model.condition

import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.base.identifier.Identifier

/** One condition vocabulary for rule admission, waits, branches and repetition. */
data class ConditionSet(val conditions: List<Condition> = emptyList(), val operator: Int = AND) {
    fun isComplete(): Boolean = operator in setOf(AND, OR) && conditions.isNotEmpty() &&
        conditions.all { it.isComplete() } && conditions.map { it.id }.distinct().size == conditions.size

    fun forEvent(eventId: Identifier): ConditionSet = copy(conditions = conditions.map { it.copyWithNewId(eventId) })
}
