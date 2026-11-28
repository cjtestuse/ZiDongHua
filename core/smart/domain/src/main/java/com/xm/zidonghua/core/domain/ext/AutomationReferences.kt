package com.xm.zidonghua.core.domain.ext

import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.domain.model.event.*

fun Condition.counterReadNames(): Set<String> = when (this) {
    is ScreenCondition.Number -> setOfNotNull((counterValue as? CounterOperationValue.Counter)?.value)
    is TriggerCondition.OnCounterCountReached -> setOfNotNull(counterName, (counterValue as? CounterOperationValue.Counter)?.value)
    else -> emptySet()
}

fun Condition.replaceCounterName(old: String, new: String): Condition = when (this) {
    is ScreenCondition.Number -> copy(counterValue = counterValue.renamed(old, new))
    is TriggerCondition.OnCounterCountReached -> copy(counterName = if (counterName == old) new else counterName,
        counterValue = counterValue.renamed(old, new))
    else -> this
}

private fun CounterOperationValue.renamed(old: String, new: String): CounterOperationValue =
    if (this is CounterOperationValue.Counter && value == old) CounterOperationValue.Counter(new) else this

private fun ConditionSet.renamed(old: String, new: String) = copy(conditions = conditions.map { it.replaceCounterName(old, new) })

fun Action.replaceCounterName(old: String, new: String): Action = when (this) {
    is ChangeCounter -> copy(counterName = if (counterName == old) new else counterName, operationValue = operationValue.renamed(old, new))
    is Notification -> copy(messageText = messageText.replace("{$old}", "{$new}"))
    is SetText -> copy(text = text.replace("{$old}", "{$new}"))
    is WaitCondition -> copy(conditionSet = conditionSet.renamed(old, new))
    is ConditionalActionGroup -> copy(conditionSet = conditionSet.renamed(old, new),
        thenActions = thenActions.map { it.replaceCounterName(old, new) }, elseActions = elseActions.map { it.replaceCounterName(old, new) })
    else -> this
}

fun RuleEvent.replaceCounterName(old: String, new: String): RuleEvent {
    val replaced = copyBase(conditions = conditions.map { it.replaceCounterName(old, new) }, actions = actions.map { it.replaceCounterName(old, new) })
    return replaced.copy(actionGroupRepetition = replaced.actionGroupRepetition.copy(
        endConditions = replaced.actionGroupRepetition.endConditions.renamed(old, new)))
}
