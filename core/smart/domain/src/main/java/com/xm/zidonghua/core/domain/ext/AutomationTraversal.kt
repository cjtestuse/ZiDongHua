package com.xm.zidonghua.core.domain.ext

import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.event.RuleEvent

fun Action.allConditions(): List<Condition> = when (this) {
    is WaitCondition -> conditionSet.conditions
    is ConditionalActionGroup -> conditionSet.conditions + (thenActions + elseActions).flatMap { it.allConditions() }
    else -> emptyList()
}

fun RuleEvent.allConditions(): List<Condition> = conditions + actions.flatMap { it.allConditions() } +
    actionGroupRepetition.endConditions.conditions

fun Action.allActions(): List<Action> = listOf(this) + if (this is ConditionalActionGroup)
    (thenActions + elseActions).flatMap { it.allActions() } else emptyList()

fun RuleEvent.allActions(): List<Action> = actions.flatMap { it.allActions() }
