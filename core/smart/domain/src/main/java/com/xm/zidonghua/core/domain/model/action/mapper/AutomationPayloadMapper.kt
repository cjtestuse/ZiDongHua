package com.xm.zidonghua.core.domain.model.action.mapper

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.entity.*
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.action.intent.toEntity
import com.xm.zidonghua.core.domain.model.action.toggleevent.toEntity
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.condition.toEntity
import com.xm.zidonghua.core.domain.model.condition.toDomain
import com.xm.zidonghua.core.domain.model.event.*

private fun Identifier.inlineId(): Long = tempId ?: databaseId

internal fun ConditionSet.toPayload() = ConditionSetEntity(conditions.map {
    it.toEntity().copy(id = it.id.inlineId(), eventId = it.eventId.inlineId())
}, operator)

internal fun ConditionSetEntity.toDomain(eventId: Identifier) = ConditionSet(
    conditions.map { it.toDomain(cleanIds = true).copyWithNewId(eventId) }, operator)

internal fun ActionGroupRepetition.encodePayload() = AutomationPayloadCodec.encode(ActionGroupRepetitionEntity(
    mode.name, count, endConditions.toPayload().rekeyInlineIdentifiers(), checkIntervalMs))

internal fun String.decodeRepetition(eventId: Identifier): ActionGroupRepetition = AutomationPayloadCodec.decodeRepetition(this).let {
    ActionGroupRepetition(ActionGroupRepeatMode.valueOf(it.mode), it.count, it.endConditions.toDomain(eventId), it.checkIntervalMs)
}

/** Children are inline configuration. Their identifiers stay stable, without allocating SQL rows. */
private fun Action.toInlineEntity(): CompleteActionEntity {
    val entity = toEntity().copy(id = id.inlineId(), eventId = eventId.inlineId(),
        clickOnConditionId = (this as? Click)?.clickOnConditionId?.inlineId())
    return CompleteActionEntity(entity,
        (this as? Intent)?.extras.orEmpty().map { extra -> extra.toEntity().copy(id = extra.id.inlineId(), actionId = id.inlineId()) },
        (this as? ToggleEvent)?.eventToggles.orEmpty().map { toggle -> toggle.toEntity().copy(
            id = toggle.id.inlineId(), actionId = id.inlineId(), toggleEventId = toggle.targetEventId!!.let { it.tempId ?: it.databaseId }) })
}

internal fun Action.toAutomationEntity(): ActionEntity {
    val (type, payload) = when (this) {
        is Touch -> ActionType.TOUCH to AutomationActionPayload(gesture = gesture, referenceWidth = referenceWidth, referenceHeight = referenceHeight)
        is WaitCondition -> ActionType.WAIT_CONDITION to AutomationActionPayload(conditionSet = conditionSet.toPayload(),
            timeoutMs = timeoutMs, checkIntervalMs = checkIntervalMs, onTimeout = onTimeout.name)
        is ConditionalActionGroup -> ActionType.CONDITIONAL_GROUP to AutomationActionPayload(conditionSet = conditionSet.toPayload(),
            thenActions = thenActions.map { it.toInlineEntity() }, elseActions = elseActions.map { it.toInlineEntity() })
        else -> error("Not an inline action")
    }
    return ActionEntity(id.databaseId, eventId.databaseId, priority, name!!, type,
        payload = AutomationPayloadCodec.encode(payload.rekeyInlineIdentifiers(type)),
        repeatCount = (this as? Touch)?.repeatCount ?: 1,
        isRepeatInfinite = (this as? Touch)?.isRepeatInfinite ?: false,
        repeatDelayMs = (this as? Touch)?.repeatDelayMs ?: 0)
}

internal fun CompleteActionEntity.toAutomationAction(cleanIds: Boolean): Action {
    val payload = AutomationPayloadCodec.decode(requireNotNull(action.payload)).also { it.validateInlineConfiguration(action.type) }
    val id = Identifier(action.id, cleanIds)
    val eventId = Identifier(action.eventId, cleanIds)
    return when (action.type) {
        ActionType.TOUCH -> Touch(id, eventId, action.name, action.priority, payload.gesture,
            action.repeatCount, action.isRepeatInfinite, action.repeatDelayMs, payload.referenceWidth, payload.referenceHeight)
        ActionType.WAIT_CONDITION -> WaitCondition(id, eventId, action.name, action.priority,
            payload.conditionSet.toDomain(eventId), payload.timeoutMs, payload.checkIntervalMs, WaitTimeoutBehavior.valueOf(payload.onTimeout))
        ActionType.CONDITIONAL_GROUP -> {
            require((payload.thenActions + payload.elseActions).none { it.action.type == ActionType.CONDITIONAL_GROUP }) { "Nested conditional groups are not supported" }
            ConditionalActionGroup(id, eventId, action.name, action.priority, payload.conditionSet.toDomain(eventId),
                payload.thenActions.map { it.toInlineDomain(cleanIds, eventId) },
                payload.elseActions.map { it.toInlineDomain(cleanIds, eventId) })
        }
        else -> error("Not an inline action")
    }
}

private fun CompleteActionEntity.toInlineDomain(cleanIds: Boolean, eventId: Identifier): Action {
    val result = toDomain(true).copyBase(eventId = eventId)
    return if (result is ToggleEvent) result.copy(eventToggles = result.eventToggles.mapIndexed { index, toggle ->
        toggle.copy(targetEventId = Identifier(eventsToggle[index].toggleEventId, cleanIds))
    }) else result
}

/** Resolve only external references. Local condition identifiers belong to their inline group. */
internal fun Action.resolveInlineEventReferences(resolve: (Identifier) -> Identifier): Action = when (this) {
    is ConditionalActionGroup -> copy(thenActions = thenActions.map { it.resolveInlineEventReferences(resolve) },
        elseActions = elseActions.map { it.resolveInlineEventReferences(resolve) })
    is ToggleEvent -> copy(eventToggles = eventToggles.map { it.copy(targetEventId = it.targetEventId?.let(resolve)) })
    else -> this
}
