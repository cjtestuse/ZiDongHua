package com.xm.zidonghua.core.domain.model.event

import com.xm.zidonghua.core.domain.model.action.MAX_REPEAT_COUNT
import com.xm.zidonghua.core.domain.model.condition.ConditionSet

enum class ActionGroupRepeatMode { ONCE, COUNT, UNTIL }

/** Repeats the entire action group within one rule trigger; independent of trigger limits. */
data class ActionGroupRepetition(
    val mode: ActionGroupRepeatMode = ActionGroupRepeatMode.ONCE,
    val count: Int = 1,
    val endConditions: ConditionSet = ConditionSet(),
    val checkIntervalMs: Long = 250,
) {
    fun isComplete(): Boolean = checkIntervalMs in 50..60_000 && when (mode) {
        ActionGroupRepeatMode.ONCE -> true
        ActionGroupRepeatMode.COUNT -> count in 1..MAX_REPEAT_COUNT
        ActionGroupRepeatMode.UNTIL -> endConditions.isComplete()
    }
}
