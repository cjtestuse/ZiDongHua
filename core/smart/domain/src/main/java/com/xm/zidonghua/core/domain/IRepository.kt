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
package com.xm.zidonghua.core.domain

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import kotlinx.coroutines.flow.Flow

/** Local scenes, their unified rules, counters and owned condition images. */
interface IRepository {
    val scenarioSummaries: Flow<List<ScenarioSummary>>
    val scenarios: Flow<List<Scenario>>
    val allRules: Flow<List<RuleEvent>>
    /** Includes conditions inside action groups and repetition end conditions. */
    val allConditions: Flow<List<Condition>>
    /** Includes actions inside conditional groups. */
    val allActions: Flow<List<Action>>
    val rulesCount: Flow<Int>
    val actionsCount: Flow<Int>

    suspend fun addScenario(scenario: Scenario): Long
    suspend fun addScenarioCopy(scenarioId: Long, copyName: String): Long?
    suspend fun updateScenario(scenario: Scenario, events: List<RuleEvent>, counters: List<Counter>): Boolean
    /** All definitions commit or roll back together. Expected definitions protect referenced scenes against stale edits. */
    suspend fun updateConfigurations(configurations: List<com.xm.zidonghua.core.domain.model.scenario.ScenarioConfiguration>,
        expected: List<com.xm.zidonghua.core.domain.model.scenario.ScenarioConfiguration>): Boolean
    suspend fun deleteScenario(scenarioId: Identifier)
    suspend fun markAsUsed(scenarioId: Identifier)
    suspend fun getScenario(scenarioId: Long): Scenario?
    fun getScenarioFlow(scenarioId: Long): Flow<Scenario?>
    suspend fun getRules(scenarioId: Long): List<RuleEvent>
    fun getRulesFlow(scenarioId: Long): Flow<List<RuleEvent>>
    suspend fun getCounters(scenarioId: Long): List<Counter>
    fun getCountersFlow(scenarioId: Long): Flow<List<Counter>>
    suspend fun getConditionName(conditionId: Identifier): String?
    suspend fun getEventName(eventId: Identifier): String?
}
