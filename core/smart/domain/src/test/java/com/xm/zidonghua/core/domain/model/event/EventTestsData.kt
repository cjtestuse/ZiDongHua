/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.core.domain.model.event

import com.xm.zidonghua.core.database.entity.EventEntity
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.ConditionOperator
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.scenario.ScenarioTestsData
import com.xm.zidonghua.core.domain.utils.asIdentifier

internal object EventTestsData {

    const val EVENT_SCENARIO_ID = ScenarioTestsData.SCENARIO_ID
    const val EVENT_ID = 1667L
    const val EVENT_NAME = "EventName"
    const val EVENT_CONDITION_OPERATOR = AND
    const val EVENT_ENABLED_ON_START = true

    fun getNewImageEventEntity(
        id: Long = EVENT_ID,
        name: String = EVENT_NAME,
        @ConditionOperator conditionOperator: Int = EVENT_CONDITION_OPERATOR,
        enabledOnStart: Boolean = EVENT_ENABLED_ON_START,
        scenarioId: Long,
        priority: Int = 0,
        cooldownMs: Long = 0,
    ) = EventEntity(id, scenarioId, name, conditionOperator, priority, enabledOnStart, detectionCooldownMs = cooldownMs, keepDetecting = false)

    fun getNewTriggerEventEntity(
        id: Long = EVENT_ID,
        name: String = EVENT_NAME,
        @ConditionOperator conditionOperator: Int = EVENT_CONDITION_OPERATOR,
        enabledOnStart: Boolean = EVENT_ENABLED_ON_START,
        scenarioId: Long,
    ) = EventEntity(id, scenarioId, name, conditionOperator, 0, enabledOnStart, keepDetecting = false, detectionCooldownMs = 0L)

    fun getNewImageEvent(
        id: Long = EVENT_ID,
        name: String = EVENT_NAME,
        @ConditionOperator conditionOperator: Int = EVENT_CONDITION_OPERATOR,
        enabledOnStart: Boolean = EVENT_ENABLED_ON_START,
        actions: List<Action> = emptyList(),
        conditions: List<ScreenCondition.Image> = emptyList(),
        scenarioId: Long,
        priority: Int = 0,
        cooldownMs: Long = 0,
    ) = RuleEvent(id.asIdentifier(), scenarioId.asIdentifier(), name, conditionOperator, actions, conditions, enabledOnStart, priority, cooldownMs = cooldownMs, keepDetecting = false)

    fun getNewTriggerEvent(
        id: Long = EVENT_ID,
        name: String = EVENT_NAME,
        @ConditionOperator conditionOperator: Int = EVENT_CONDITION_OPERATOR,
        enabledOnStart: Boolean = EVENT_ENABLED_ON_START,
        actions: List<Action> = emptyList(),
        conditions: List<TriggerCondition> = emptyList(),
        scenarioId: Long,
    ) = RuleEvent(id.asIdentifier(), scenarioId.asIdentifier(), name, conditionOperator, actions, conditions, enabledOnStart)
}