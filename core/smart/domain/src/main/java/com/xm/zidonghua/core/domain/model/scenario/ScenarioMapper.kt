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
package com.xm.zidonghua.core.domain.model.scenario

import com.xm.zidonghua.core.database.entity.ScenarioSummaryEntity
import com.xm.zidonghua.core.base.ScenarioStats
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.entity.CompleteScenario
import com.xm.zidonghua.core.database.entity.ScenarioEntity
import com.xm.zidonghua.core.database.entity.ScenarioStatsEntity
import com.xm.zidonghua.core.database.entity.ScenarioWithEvents
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.counter.toDomain
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.event.toDomain

/** @return the entity equivalent of this scenario. */
internal fun Scenario.toEntity() = ScenarioEntity(
    id = id.databaseId,
    name = name,
    detectionQuality = detectionQuality,
    randomize = randomize,
    keepScreenOn = keepScreenOn,
    computeRate = computeRate,
    maxDurationMin = maxDurationMin,
    isDurationInfinite = isDurationInfinite,
    createdAtMs = createdAtMs,
    executionCount = executionCount,
    isExecutionInfinite = isExecutionInfinite,
)

/** @return the scenario for this entity. */
internal fun ScenarioWithEvents.toDomain(asDomain: Boolean = false) = Scenario(
    id = Identifier(id = scenario.id, asTemporary = asDomain),
    name = scenario.name,
    detectionQuality = scenario.detectionQuality,
    computeRate = scenario.computeRate,
    maxDurationMin = scenario.maxDurationMin,
    isDurationInfinite = scenario.isDurationInfinite,
    createdAtMs = scenario.createdAtMs,
    executionCount = scenario.executionCount,
    isExecutionInfinite = scenario.isExecutionInfinite,
    randomize = scenario.randomize,
    keepScreenOn = scenario.keepScreenOn,
    eventCount = events.size,
    stats = stats.toDomain(),
)

/** @return the scenario for this entity. */
fun CompleteScenario.toDomain(cleanIds: Boolean = false): Triple<Scenario, List<RuleEvent>, List<Counter>> =
    Triple(
        scenario.toDomain(cleanIds),
        events.map { completeEventEntity -> completeEventEntity.toDomain(cleanIds) },
        counters.map { counter -> counter.toDomain() }
    )

/** @return the scenario for this entity. */
private fun ScenarioEntity.toDomain(cleanIds: Boolean = false) = Scenario(
    id = Identifier(id = id, asTemporary = cleanIds),
    name = name,
    detectionQuality = detectionQuality,
    randomize = randomize,
    keepScreenOn = keepScreenOn,
    computeRate = computeRate,
    maxDurationMin = maxDurationMin,
    isDurationInfinite = isDurationInfinite,
    createdAtMs = createdAtMs,
    executionCount = executionCount,
    isExecutionInfinite = isExecutionInfinite,
)

private fun ScenarioStatsEntity?.toDomain() =
    if (this == null) ScenarioStats(
        lastStartTimestampMs = 0,
        startCount = 0,
    ) else ScenarioStats(
        lastStartTimestampMs = lastStartTimestampMs,
        startCount = startCount,
    )

internal fun ScenarioSummaryEntity.toSummary(asDomain: Boolean = false) = ScenarioSummary(
    id = Identifier(id = scenario.id, asTemporary = asDomain),
    name = scenario.name,
    detectionQuality = scenario.detectionQuality,
    randomize = scenario.randomize,
    keepScreenOn = scenario.keepScreenOn,
    computeRate = scenario.computeRate,
    maxDurationMin = scenario.maxDurationMin,
    isDurationInfinite = scenario.isDurationInfinite,
    createdAtMs = scenario.createdAtMs,
    executionCount = scenario.executionCount,
    isExecutionInfinite = scenario.isExecutionInfinite,
    eventCount = eventCount,
    stats = ScenarioStatsEntity(
        id = 0,
        scenarioId = scenario.id,
        lastStartTimestampMs = lastStartTimestampMs ?: 0,
        startCount = startCount ?: 0,
    ).toDomain(),
)
