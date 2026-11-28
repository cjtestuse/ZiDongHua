package com.xm.zidonghua.core.database.entity

import java.util.UUID

private fun newInlineId(): Long = UUID.randomUUID().mostSignificantBits or Long.MIN_VALUE

/** Inline IDs use a separate negative namespace and survive normal saves. Copies receive fresh IDs. */
fun ConditionSetEntity.rekeyInlineIdentifiers(force: Boolean = false): ConditionSetEntity =
    copy(conditions = conditions.map { it.copy(id = if (force || it.id >= 0) newInlineId() else it.id) })

fun AutomationActionPayload.rekeyInlineIdentifiers(type: ActionType, force: Boolean = false): AutomationActionPayload {
    val set = conditionSet.rekeyInlineIdentifiers(force)
    val conditionIds = conditionSet.conditions.zip(set.conditions).associate { it.first.id to it.second.id }
    fun child(item: CompleteActionEntity): CompleteActionEntity {
        require(item.action.type != ActionType.CONDITIONAL_GROUP) { "Nested conditional group" }
        val id = if (force || item.action.id >= 0) newInlineId() else item.action.id
        val payload = if (item.action.type == ActionType.WAIT_CONDITION) AutomationPayloadCodec.encode(
            AutomationPayloadCodec.decode(requireNotNull(item.action.payload)).rekeyInlineIdentifiers(ActionType.WAIT_CONDITION, force)) else item.action.payload
        return item.copy(action = item.action.copy(id = id, clickOnConditionId = item.action.clickOnConditionId?.let { conditionIds[it] ?: it }, payload = payload),
            intentExtras = item.intentExtras.map { it.copy(id = if (force || it.id >= 0) newInlineId() else it.id, actionId = id) },
            eventsToggle = item.eventsToggle.map { it.copy(id = if (force || it.id >= 0) newInlineId() else it.id, actionId = id) })
    }
    return when (type) {
        ActionType.TOUCH -> { require(conditionSet.conditions.isEmpty() && thenActions.isEmpty() && elseActions.isEmpty()); this }
        ActionType.WAIT_CONDITION -> {
            require(gesture == null && referenceWidth == null && referenceHeight == null && thenActions.isEmpty() && elseActions.isEmpty())
            copy(conditionSet = set)
        }
        ActionType.CONDITIONAL_GROUP -> {
            require(gesture == null && referenceWidth == null && referenceHeight == null)
            copy(conditionSet = set, thenActions = thenActions.map(::child), elseActions = elseActions.map(::child))
        }
        else -> error("Not an inline action")
    }
}

fun CompleteEventEntity.rekeyInlineIdentifiers(): CompleteEventEntity = copy(
    actions = actions.map { item -> if (item.action.type in setOf(ActionType.TOUCH, ActionType.WAIT_CONDITION, ActionType.CONDITIONAL_GROUP))
        item.copy(action = item.action.copy(payload = AutomationPayloadCodec.encode(
            AutomationPayloadCodec.decode(requireNotNull(item.action.payload)).rekeyInlineIdentifiers(item.action.type, force = true)))) else item },
    event = event.copy(actionGroupRepetition = event.actionGroupRepetition?.let { encoded ->
        val repetition = AutomationPayloadCodec.decodeRepetition(encoded)
        AutomationPayloadCodec.encode(repetition.copy(endConditions = repetition.endConditions.rekeyInlineIdentifiers(force = true)))
    }),
)

/** Reject ignored fields and ambiguous inline identities in the current storage/archive format. */
fun AutomationActionPayload.validateInlineConfiguration(type: ActionType) {
    fun validateSet(set: ConditionSetEntity) {
        require(set.conditions.all { it.id < 0 } && set.conditions.map { it.id }.distinct().size == set.conditions.size) {
            "Invalid inline condition identifiers"
        }
    }
    when (type) {
        ActionType.TOUCH -> require(conditionSet.conditions.isEmpty() && thenActions.isEmpty() && elseActions.isEmpty())
        ActionType.WAIT_CONDITION -> {
            require(gesture == null && referenceWidth == null && referenceHeight == null && thenActions.isEmpty() && elseActions.isEmpty())
            validateSet(conditionSet)
        }
        ActionType.CONDITIONAL_GROUP -> {
            require(gesture == null && referenceWidth == null && referenceHeight == null)
            validateSet(conditionSet)
            val children = thenActions + elseActions
            require(children.all { it.action.id < 0 && it.action.type != ActionType.CONDITIONAL_GROUP })
            require(children.map { it.action.id }.distinct().size == children.size)
            children.forEach { child ->
                if (child.action.type == ActionType.WAIT_CONDITION)
                    AutomationPayloadCodec.decode(requireNotNull(child.action.payload)).validateInlineConfiguration(ActionType.WAIT_CONDITION)
            }
        }
        else -> error("Not an inline action")
    }
}
