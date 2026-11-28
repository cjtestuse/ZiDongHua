package com.xm.zidonghua.core.database.entity

/** The single archive/storage traversal includes conditions inside actions and rule repetition. */
fun CompleteActionEntity.allActions(): List<CompleteActionEntity> = listOf(this) +
    if (action.type == ActionType.CONDITIONAL_GROUP) AutomationPayloadCodec.decode(requireNotNull(action.payload)).let {
        require((it.thenActions + it.elseActions).none { child -> child.action.type == ActionType.CONDITIONAL_GROUP })
        (it.thenActions + it.elseActions).flatMap { child -> child.allActions() }
    } else emptyList()

fun CompleteEventEntity.allConditions(): List<ConditionEntity> = conditions + actions.flatMap { action ->
    action.allActions().filter { it.action.type in setOf(ActionType.WAIT_CONDITION, ActionType.CONDITIONAL_GROUP) }
        .flatMap { AutomationPayloadCodec.decode(requireNotNull(it.action.payload)).conditionSet.conditions }
} + event.actionGroupRepetition?.let { AutomationPayloadCodec.decodeRepetition(it).endConditions.conditions }.orEmpty()

/** Transform owned captures and cross-scene references at every level, preserving the ordinary schema. */
fun CompleteEventEntity.mapConfiguration(
    condition: (ConditionEntity) -> ConditionEntity = { it },
    transformAction: (ActionEntity) -> ActionEntity = { it },
): CompleteEventEntity {
    fun mapAction(item: CompleteActionEntity, depth: Int = 0): CompleteActionEntity {
        val action = item.action
        val payload = if (action.type in setOf(ActionType.WAIT_CONDITION, ActionType.CONDITIONAL_GROUP)) {
            val decoded = AutomationPayloadCodec.decode(requireNotNull(action.payload))
            require(depth == 0 || action.type != ActionType.CONDITIONAL_GROUP) { "Nested conditional group" }
            AutomationPayloadCodec.encode(decoded.copy(conditionSet = decoded.conditionSet.copy(conditions = decoded.conditionSet.conditions.map(condition)),
                thenActions = decoded.thenActions.map { mapAction(it, depth + 1) }, elseActions = decoded.elseActions.map { mapAction(it, depth + 1) }))
        } else action.payload
        return item.copy(action = transformAction(action.copy(payload = payload)))
    }
    return copy(conditions = conditions.map(condition), actions = actions.map { mapAction(it) },
        event = event.copy(actionGroupRepetition = event.actionGroupRepetition?.let { encoded ->
            val repetition = AutomationPayloadCodec.decodeRepetition(encoded)
            AutomationPayloadCodec.encode(repetition.copy(endConditions = repetition.endConditions.copy(conditions = repetition.endConditions.conditions.map(condition))))
        }))
}
