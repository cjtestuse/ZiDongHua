package com.xm.zidonghua.core.database.entity

import com.xm.zidonghua.core.base.gesture.TouchGesture
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Inline values owned by an action/rule, never a second scene database. */
@Serializable
data class ConditionSetEntity(val conditions: List<ConditionEntity> = emptyList(), val operator: Int = 1)

@Serializable
data class AutomationActionPayload(
    val gesture: TouchGesture? = null,
    val referenceWidth: Int? = null,
    val referenceHeight: Int? = null,
    val conditionSet: ConditionSetEntity = ConditionSetEntity(),
    val timeoutMs: Long = 30_000,
    val checkIntervalMs: Long = 250,
    val onTimeout: String = "STOP",
    val thenActions: List<CompleteActionEntity> = emptyList(),
    val elseActions: List<CompleteActionEntity> = emptyList(),
)

@Serializable
data class ActionGroupRepetitionEntity(
    val mode: String = "ONCE",
    val count: Int = 1,
    val endConditions: ConditionSetEntity = ConditionSetEntity(),
    val checkIntervalMs: Long = 250,
)

/** Current format only: malformed/unknown fields must be rejected rather than silently discarded. */
object AutomationPayloadCodec {
    private val json = Json { encodeDefaults = true }
    fun encode(payload: AutomationActionPayload): String = json.encodeToString(AutomationActionPayload.serializer(), payload)
    fun decode(value: String): AutomationActionPayload = json.decodeFromString(AutomationActionPayload.serializer(), value)
    fun encode(repetition: ActionGroupRepetitionEntity): String = json.encodeToString(ActionGroupRepetitionEntity.serializer(), repetition)
    fun decodeRepetition(value: String): ActionGroupRepetitionEntity = json.decodeFromString(ActionGroupRepetitionEntity.serializer(), value)
}
