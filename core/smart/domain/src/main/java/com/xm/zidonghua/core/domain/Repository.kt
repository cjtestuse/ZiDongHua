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

import android.util.Log

import com.xm.zidonghua.core.base.extensions.mapList
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.domain.data.ScenarioDataSource
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.counter.toDomain
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.event.toDomain
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.core.domain.model.scenario.toSummary
import com.xm.zidonghua.core.domain.model.scenario.toDomain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import javax.inject.Inject

/**
 * Repository for the database and bitmap manager.
 * Provide the access to the scenario, events, actions and conditions from the database and the conditions bitmap from
 * the application data folder.
 */
internal class Repository @Inject internal constructor(
    private val dataSource: ScenarioDataSource,
    private val bitmapRepository: BitmapRepository,
    @Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): IRepository {

    override val scenarioSummaries: Flow<List<ScenarioSummary>> = dataSource.scenarioSummaries().mapList { it.toSummary() }

    override suspend fun addScenarioCopy(scenarioId: Long, copyName: String): Long? {
        val (scenario, events, counters) = dataSource.getCompleteScenario(scenarioId)?.toDomain(cleanIds = true) ?: return null
        return dataSource.addCompleteScenario(scenario.copy(name = copyName, createdAtMs = System.currentTimeMillis()), events, counters, ::clearRemovedConditionsBitmaps)
    }

    override val scenarios: Flow<List<Scenario>>
        get() = dataSource.scenarios().mapList { it.toDomain() }

    override val allRules: Flow<List<RuleEvent>>
        get() = dataSource.getAllEvents().mapList { it.toDomain() }.flowOn(ioDispatcher)

    override val allConditions: Flow<List<Condition>>
        get() = allRules.map { rules -> rules.flatMap { it.allConditions() } }.flowOn(ioDispatcher)

    override val allActions: Flow<List<Action>>
        get() = allRules.map { rules -> rules.flatMap { it.allActions() } }.flowOn(ioDispatcher)

    override val rulesCount: Flow<Int>
        get() = allRules.map { it.size }

    override val actionsCount: Flow<Int>
        get() = allActions.map { it.size }

    override suspend fun getScenario(scenarioId: Long): Scenario? =
        dataSource.getScenario(scenarioId)?.toDomain()

    override fun getScenarioFlow(scenarioId: Long): Flow<Scenario?> =
        dataSource.getScenarioFlow(scenarioId).map { it?.toDomain() }

    override suspend fun getRules(scenarioId: Long): List<RuleEvent> =
        withContext(ioDispatcher) { dataSource.getRules(scenarioId).map { it.toDomain() } }

    override fun getRulesFlow(scenarioId: Long): Flow<List<RuleEvent>> =
        dataSource.getRulesFlow(scenarioId).mapList { it.toDomain() }.flowOn(ioDispatcher)

    override fun getCountersFlow(scenarioId: Long): Flow<List<Counter>> =
        dataSource.getCountersFlow(scenarioId).mapList { it.toDomain() }

    override suspend fun getCounters(scenarioId: Long): List<Counter> =
        dataSource.getCounters(scenarioId).map { it.toDomain() }

    override suspend fun getConditionName(conditionId: Identifier): String? =
        dataSource.getConditionName(conditionId.databaseId)

    override suspend fun getEventName(eventId: Identifier): String? =
        dataSource.getEventName(eventId.databaseId)

    override suspend fun addScenario(scenario: Scenario): Long =
        dataSource.addScenario(scenario)

    override suspend fun deleteScenario(scenarioId: Identifier): Unit =
        dataSource.deleteScenario(scenarioId, ::clearRemovedConditionsBitmaps).also {
            com.xm.zidonghua.core.domain.timing.TimingAnalysisCache.invalidate(scenarioId)
        }

    override suspend fun markAsUsed(scenarioId: Identifier) {
        dataSource.markAsUsed(scenarioId.databaseId)
    }

    override suspend fun updateScenario(scenario: Scenario, events: List<RuleEvent>, counters: List<Counter>): Boolean =
        dataSource.updateScenario(scenario, events, counters, ::clearRemovedConditionsBitmaps).also { saved ->
            if (saved) com.xm.zidonghua.core.domain.timing.TimingAnalysisCache.invalidate(scenario.id)
        }

    override suspend fun updateConfigurations(configurations: List<com.xm.zidonghua.core.domain.model.scenario.ScenarioConfiguration>,
        expected: List<com.xm.zidonghua.core.domain.model.scenario.ScenarioConfiguration>): Boolean =
        dataSource.updateConfigurations(configurations, expected, ::clearRemovedConditionsBitmaps).also { saved ->
            if (saved) configurations.forEach { com.xm.zidonghua.core.domain.timing.TimingAnalysisCache.invalidate(it.scenario.id) }
        }

    /**
     * Remove bitmaps from the application data folder.
     * @param removedPath the list of path for the bitmaps to be removed.
     */
    private suspend fun clearRemovedConditionsBitmaps(removedPath: List<String>) {
        val deletedPaths = removedPath.distinct().filter { path ->
            path.isNotEmpty() && dataSource.getImageConditionPathUsageCount(path) == 0
        }

        Log.d(TAG, "Removed conditions count: ${removedPath.size}; Unused bitmaps after removal: ${deletedPaths.size}")
        if (deletedPaths.isNotEmpty()) bitmapRepository.deleteImageConditionBitmaps(deletedPaths)
    }
}

/** Tag for logs. */
private const val TAG = "RepositoryImpl"
