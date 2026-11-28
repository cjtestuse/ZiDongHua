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

import com.xm.zidonghua.core.database.entity.CompleteEventEntity
import com.xm.zidonghua.core.database.entity.rekeyInlineIdentifiers
import com.xm.zidonghua.core.database.entity.EventEntity
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.base.interfaces.sortedByPriority
import com.xm.zidonghua.core.domain.model.action.mapper.toDomain
import com.xm.zidonghua.core.domain.model.action.mapper.encodePayload
import com.xm.zidonghua.core.domain.model.action.mapper.decodeRepetition
import com.xm.zidonghua.core.domain.model.condition.toDomain

internal fun RuleEvent.toEntity() = EventEntity(
    id = id.databaseId,
    scenarioId = scenarioId.databaseId,
    name = name,
    conditionOperator = conditionOperator,
    priority = priority,
    keepDetecting = keepDetecting,
    enabledOnStart = enabledOnStart,
    detectionCooldownMs = cooldownMs,
    repeatCount = repeatCount,
    isRepeatInfinite = isRepeatInfinite,
    actionGroupRepetition = actionGroupRepetition.takeUnless { it == ActionGroupRepetition() }?.encodePayload(),
    randomize = randomize,
)

/** Convert a persisted rule, rekeying inline identities only for a copy. */
internal fun CompleteEventEntity.toDomain(cleanIds: Boolean = false): RuleEvent = with(if (cleanIds) rekeyInlineIdentifiers() else this) {
    RuleEvent(
        id = Identifier(id = event.id, asTemporary = cleanIds),
        scenarioId = Identifier(id = event.scenarioId, asTemporary = cleanIds),
        name= event.name,
        conditionOperator = event.conditionOperator,
        priority = event.priority,
        enabledOnStart = event.enabledOnStart,
        keepDetecting = event.keepDetecting == true,
        actions = actions.map { it.toDomain(cleanIds) }.sortedByPriority().toMutableList(),
        conditions = conditions.sortedBy { it.priority }.map { it.toDomain(cleanIds) }.toMutableList(),
        cooldownMs = event.detectionCooldownMs ?: 0L,
        repeatCount = event.repeatCount,
        isRepeatInfinite = event.isRepeatInfinite,
        actionGroupRepetition = event.actionGroupRepetition?.decodeRepetition(Identifier(event.id, cleanIds)) ?: ActionGroupRepetition(),
        randomize = event.randomize,
    )

}
