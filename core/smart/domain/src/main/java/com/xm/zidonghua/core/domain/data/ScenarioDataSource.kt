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
package com.xm.zidonghua.core.domain.data

import com.xm.zidonghua.core.domain.model.scenario.toDomain

import com.xm.zidonghua.core.base.diagnostics.*

import android.util.Log
import androidx.room.withTransaction

import com.xm.zidonghua.core.base.DatabaseListUpdater
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.base.interfaces.areComplete
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.entity.ActionEntity
import com.xm.zidonghua.core.database.entity.CompleteEventEntity
import com.xm.zidonghua.core.database.entity.CompleteScenario
import com.xm.zidonghua.core.database.entity.ConditionEntity
import com.xm.zidonghua.core.database.entity.CountersEntity
import com.xm.zidonghua.core.database.entity.EventEntity
import com.xm.zidonghua.core.database.entity.allConditions
import com.xm.zidonghua.core.domain.ext.allConditions as domainConditions
import kotlinx.coroutines.flow.map
import com.xm.zidonghua.core.database.entity.EventToggleEntity
import com.xm.zidonghua.core.database.entity.IntentExtraEntity
import com.xm.zidonghua.core.database.entity.ScenarioWithEvents
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Intent
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle
import com.xm.zidonghua.core.domain.model.action.intent.IntentExtra
import com.xm.zidonghua.core.domain.model.action.intent.toEntity
import com.xm.zidonghua.core.domain.model.action.mapper.toEntity
import com.xm.zidonghua.core.domain.model.action.mapper.resolveInlineEventReferences
import com.xm.zidonghua.core.domain.model.action.toggleevent.toEntity
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.toEntity
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.counter.toEntity
import com.xm.zidonghua.core.domain.model.event.toEntity
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.model.scenario.toEntity
import com.xm.zidonghua.core.domain.model.event.RuleEvent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

import java.lang.Exception
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class ScenarioDataSource @Inject constructor(
    private val database: ClickDatabase,
) {

    /** State of scenario during an update, to keep track of ids mapping. */
    private val scenarioUpdateState = ScenarioUpdateState()

    fun scenarios(): Flow<List<ScenarioWithEvents>> =
        database.scenarioDao().getScenariosWithEvents()

    fun scenarioSummaries() = database.scenarioDao().getScenarioSummaries()

    suspend fun getScenario(scenarioId: Long): ScenarioWithEvents? = DiagnosticLog.trace(DiagnosticOperation.SCENARIO_LOAD) { diagnostic ->
        database.scenarioDao().getScenario(scenarioId).also { if (it == null) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.NOT_FOUND) }
    }

    suspend fun getCompleteScenario(scenarioId: Long): CompleteScenario? =
        database.scenarioDao().getCompleteScenario(scenarioId)

    fun getScenarioFlow(scenarioId: Long): Flow<ScenarioWithEvents?> =
        database.scenarioDao().getScenarioFlow(scenarioId)

    suspend fun getRules(scenarioId: Long): List<CompleteEventEntity> =
        database.eventDao().getCompleteRules(scenarioId)

    fun getRulesFlow(scenarioId: Long): Flow<List<CompleteEventEntity>> =
        database.eventDao().getCompleteRulesFlow(scenarioId)

    fun getAllEvents(): Flow<List<CompleteEventEntity>> =
        database.eventDao().getAllCompleteEventsFlow()

    fun getCountersFlow(scenarioId: Long): Flow<List<CountersEntity>> =
        database.countersDao().getScenarioCountersFlow(scenarioId)

    suspend fun getCounters(scenarioId: Long): List<CountersEntity> =
        database.countersDao().getScenarioCounters(scenarioId)

    suspend fun getImageConditionPathUsageCount(path: String): Int =
        database.eventDao().getAllCompleteEvents().sumOf { event -> event.allConditions().count { it.path == path } }

    suspend fun getConditionName(conditionId: Long): String? =
        database.conditionDao().getConditionName(conditionId)

    suspend fun getEventName(eventId: Long): String? =
        database.eventDao().getEventName(eventId)

    suspend fun addScenario(scenario: Scenario): Long = DiagnosticLog.trace(DiagnosticOperation.SCENARIO_CREATE, sampled = false) { diagnostic ->
        Log.d(TAG, "Add scenario to the database: ${scenario.id}")
        require(scenario.isExecutionLimitValid()) { "Invalid scenario execution limits" }
        return@trace database.scenarioDao().add(scenario.toEntity())
    }

    suspend fun deleteScenario(scenarioId: Identifier, onImageConditionsRemoved: suspend (List<String>) -> Unit) = DiagnosticLog.trace(DiagnosticOperation.SCENARIO_DELETE, sampled = false) { diagnostic ->
        Log.d(TAG, "Delete scenario from the database: $scenarioId")

        val removedConditionsPath = database.scenarioDao().getCompleteScenario(scenarioId.databaseId)
            ?.events.orEmpty().flatMap { it.allConditions() }.mapNotNull { it.path }.distinct()

        database.scenarioDao().delete(scenarioId.databaseId)
        onImageConditionsRemoved(removedConditionsPath)

        Unit
}

    suspend fun addCompleteScenario(
        scenario: Scenario,
        events: List<RuleEvent>,
        counters: List<Counter>,
        onImageConditionsRemoved: suspend (List<String>) -> Unit,
    ): Long? = DiagnosticLog.trace(DiagnosticOperation.SCENARIO_COPY, sampled = false) { diagnostic ->
        val value = run original@ {
        Log.d(TAG, "Add scenario copy to the database: ${scenario.id}")

        require(scenario.isExecutionLimitValid()) { "Invalid scenario execution limits" }
        // Check the events correctness
        if (!events.areComplete())
            throw IllegalArgumentException("Can't update scenario content, one of the event is not complete")

        return@original try {
            var scenarioId: Identifier? = null
            val conditionsRemoved = mutableListOf<String>()
            database.withTransaction {
                // First insert the scenario to get its database id, and put it in all events
                scenarioId = Identifier(
                    databaseId = database.scenarioDao().add(scenario.toEntity())
                )

                updateEvents(
                    scenarioDbId = scenarioId.databaseId,
                    events = events,
                    onImageConditionsRemoved = { removed -> conditionsRemoved += removed },
                )

                updateCounters(
                    scenarioDbId = scenarioId.databaseId,
                    newCounters = counters,
                )
            }

            onImageConditionsRemoved(conditionsRemoved)
            scenarioId?.databaseId
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ex: Exception) {
            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = ex)
            Log.e(TAG, "Error while inserting scenario copy: ${ex.javaClass.simpleName}")
            null
        }

        }
        if (value == null) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
        value
}

    suspend fun updateScenario(
        scenario: Scenario,
        events: List<RuleEvent>,
        counters: List<Counter>,
        onImageConditionsRemoved: suspend (List<String>) -> Unit,
    ): Boolean = DiagnosticLog.trace(DiagnosticOperation.SCENARIO_SAVE, mapOf(DiagnosticMetric.COUNT to events.size.toLong()), sampled = false) { diagnostic ->
        val value = run original@ {
        Log.d(TAG, "Update scenario in the database: ${scenario.id}")
        if (!scenario.isExecutionLimitValid() || !events.areComplete()) return@original false

        return@original try {
            val conditionsRemoved = mutableListOf<String>()
            database.withTransaction {
                // Update scenario entity values
                database.scenarioDao().update(scenario.toEntity())
                // Update scenario content
                updateEvents(
                    scenarioDbId = scenario.id.databaseId,
                    events = events,
                    onImageConditionsRemoved = { removed -> conditionsRemoved += removed },
                )
                // Update counters
                updateCounters(
                    scenarioDbId = scenario.id.databaseId,
                    newCounters = counters,
                )
            }

            onImageConditionsRemoved(conditionsRemoved)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ex: Exception) {
            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = ex)
            Log.e(TAG, "Error while updating scenario: ${ex.javaClass.simpleName}")
            false
        }

        }
        if (!value) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
        value
}

    /** Called-scene wait fixes and their parent are one user save, including image ownership cleanup. */
    suspend fun updateConfigurations(
        configurations: List<com.xm.zidonghua.core.domain.model.scenario.ScenarioConfiguration>,
        expected: List<com.xm.zidonghua.core.domain.model.scenario.ScenarioConfiguration>,
        onImageConditionsRemoved: suspend (List<String>) -> Unit,
    ): Boolean {
        if (configurations.isEmpty() || configurations.map { it.scenario.id }.distinct().size != configurations.size) return false
        val removed = mutableListOf<String>()
        return try {
            database.withTransaction {
                for (original in expected) {
                    val entity = database.scenarioDao().getCompleteScenario(original.scenario.id.databaseId)
                        ?: error("Referenced scene no longer exists")
                    val (scene, rules, counters) = entity.toDomain(cleanIds = false)
                    // Usage statistics change during execution and are unrelated to a configuration edit.
                    check(scene.copy(stats = null, eventCount = rules.size) == original.scenario.copy(stats = null, eventCount = original.rules.size) &&
                        rules.sortedBy { it.priority } == original.rules.sortedBy { it.priority } &&
                        counters.sortedBy { it.counterName } == original.counters.sortedBy { it.counterName }) {
                        "Referenced scene changed during review"
                    }
                }
                for (config in configurations) {
                    check(database.scenarioDao().scenarioExists(config.scenario.id.databaseId))
                    check(updateScenario(config.scenario, config.rules, config.counters) { removed += it })
                }
            }
            onImageConditionsRemoved(removed.distinct())
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = failure)
            false
        }
    }

    suspend fun markAsUsed(scenarioDbId: Long) {
        database.scenarioDao().markAsUsed(scenarioDbId, System.currentTimeMillis())
    }

    private suspend fun updateEvents(
        scenarioDbId: Long,
        events: List<RuleEvent>,
        onImageConditionsRemoved: suspend (List<String>) -> Unit,
    ) {
        val previousPaths = database.scenarioDao().getCompleteScenario(scenarioDbId)
            ?.events.orEmpty().flatMap { it.allConditions() }.mapNotNull { it.path }.toSet()
        scenarioUpdateState.initUpdateState()
        val updater = DatabaseListUpdater<RuleEvent, EventEntity>()

        Log.d(TAG, "Updating events in the database for scenario $scenarioDbId")
        updater.refreshUpdateValues(
            currentEntities = database.eventDao().getEvents(scenarioDbId),
            newItems = events,
            mappingClosure = { event ->
                event.toEntity().apply {
                    scenarioId = scenarioDbId
                }
            }
        )

        database.eventDao().let { eventDao ->
            updater.executeUpdate(
                addList = eventDao::addEvents,
                updateList = eventDao::updateEvent,
                removeList = eventDao::deleteEvents,
                onSuccess = { addedMapping, added, updated, removed ->
                    addedMapping.forEach { (domainId, dbId) ->
                        scenarioUpdateState.addEventIdMapping(domainId, dbId)
                    }

                    updateEventsChildren(
                        events = buildList {
                            addAll(added)
                            addAll(updated)
                        },
                        onImageConditionsRemoved = onImageConditionsRemoved,
                    )

                    val retainedPaths = events.flatMap { it.allConditionsForCleanup() }.toSet()
                    onImageConditionsRemoved((previousPaths - retainedPaths).toList())
                }
            )
        }
    }

    private suspend fun updateEventsChildren(
        events: List<RuleEvent>,
        onImageConditionsRemoved: suspend (List<String>) -> Unit,
    ) {
        // Actions can reference a condition, do them all first
        events.forEach { event ->
            updateConditions(
                eventDbId = scenarioUpdateState.getEventDbId(event.id),
                newConditions = event.conditions,
                onImageConditionsRemoved = onImageConditionsRemoved,
            )
        }

        // Second iteration for actions
        events.forEach { event ->
            updateActions(
                eventDbId = scenarioUpdateState.getEventDbId(event.id),
                newActions = event.actions,
            )
        }
    }

    private suspend fun updateConditions(
        eventDbId: Long,
        newConditions: List<Condition>,
        onImageConditionsRemoved: suspend (List<String>) -> Unit,
    ) {
        val updater = DatabaseListUpdater<Condition, ConditionEntity>()

        Log.d(TAG, "Updating conditions in the database for event $eventDbId")
        updater.refreshUpdateValues(
            currentEntities = database.conditionDao().getConditions(eventDbId),
            newItems = newConditions,
            mappingClosure = { condition ->
                condition.copyWithNewId(evtId = Identifier(databaseId = eventDbId)).toEntity()
                    .copy(priority = newConditions.indexOfFirst { it.id == condition.id })
            }
        )

        database.conditionDao().let { conditionDao ->
            updater.executeUpdate(
                addList = conditionDao::addConditions,
                updateList = conditionDao::updateConditions,
                removeList = conditionDao::deleteConditions,
                onSuccess = { addedMapping, _, _, removed ->
                    addedMapping.forEach { (domainId, dbId) ->
                        scenarioUpdateState.addConditionIdMapping(domainId, dbId)
                    }

                    if (removed.isNotEmpty()) onImageConditionsRemoved(removed.mapNotNull { it.path })
                }
            )
        }
    }

    private suspend fun updateActions(eventDbId: Long, newActions: List<Action>) {
        val currentCompleteActions = database.actionDao().getCompleteActions(eventDbId)
        val currentActionsEntities = currentCompleteActions.map { it.action }
        val updater = DatabaseListUpdater<Action, ActionEntity>()

        Log.d(TAG, "Updating actions in the database for event $eventDbId")
        updater.refreshUpdateValues(
            currentEntities = currentActionsEntities,
            newItems = newActions,
            mappingClosure = { actionInEvent ->
                actionInEvent.resolveInlineEventReferences { Identifier(databaseId = scenarioUpdateState.getEventDbId(it)) }.toEntity().apply {
                    eventId = eventDbId
                    clickOnConditionId = scenarioUpdateState.getClickOnConditionDatabaseId(actionInEvent)
                }
            }
        )

        database.actionDao().let { actionDao ->
            updater.executeUpdate(
                addList = actionDao::addActions,
                updateList = actionDao::updateActions,
                removeList = actionDao::deleteActions,
                onSuccess = { addedMapping, added, updated, _ ->
                    addedMapping.forEach { (domainId, dbId) ->
                        scenarioUpdateState.addActionIdMapping(domainId, dbId)
                    }

                    updateActionsChildren(buildList {
                        addAll(added)
                        addAll(updated)
                    })
                }
            )
        }
    }

    private suspend fun updateActionsChildren(actions: List<Action>) {
        actions.forEach { action ->
            when (action) {
                is Intent -> {
                    action.extras?.let { extras ->
                        updateIntentExtras(
                            actionDbId = scenarioUpdateState.getActionDbId(action.id),
                            newExtras = extras,
                        )
                    }
                }

                is ToggleEvent -> {
                    updateEventToggles(
                        actionDbId = scenarioUpdateState.getActionDbId(action.id),
                        newToggles = action.eventToggles,
                    )
                }

                else -> Unit
            }
        }
    }

    private suspend fun updateIntentExtras(actionDbId: Long, newExtras: List<IntentExtra<out Any>>) {
        val updater = DatabaseListUpdater<IntentExtra<out Any>, IntentExtraEntity>()

        updater.refreshUpdateValues(
            currentEntities = database.actionDao().getIntentExtras(actionDbId),
            newItems = newExtras,
            mappingClosure = { item ->
                item.toEntity().apply {
                    actionId = actionDbId
                }
            }
        )

        database.actionDao().let { actionDao ->
            updater.executeUpdate(
                addList = actionDao::addIntentExtras,
                updateList = actionDao::updateIntentExtras,
                removeList = actionDao::deleteIntentExtras,
            )
        }
    }

    private suspend fun updateEventToggles(actionDbId: Long, newToggles: List<EventToggle>) {
        val updater = DatabaseListUpdater<EventToggle, EventToggleEntity>()

        updater.refreshUpdateValues(
            currentEntities = database.actionDao().getEventsToggles(actionDbId),
            newItems = newToggles,
            mappingClosure = { item ->
                item.toEntity().apply {
                    actionId = actionDbId
                    toggleEventId = scenarioUpdateState.getEventDbId(item.targetEventId)
                }
            }
        )

        database.actionDao().let { actionDao ->
            updater.executeUpdate(
                addList = actionDao::addEventToggles,
                updateList = actionDao::updateEventToggles,
                removeList = actionDao::deleteEventToggles,
            )
        }
    }

    private suspend fun updateCounters(scenarioDbId: Long, newCounters: List<Counter>) {
        val toBeRemoved = database.countersDao()
            .getScenarioCounters(scenarioDbId)
            .toMutableList()

        newCounters.forEach { counter ->
            // Discard all items added/updated from the to be removed list
            val oldIndex = toBeRemoved.indexOfFirst { oldCounter -> oldCounter.name == counter.counterName }
            if (oldIndex in toBeRemoved.indices) toBeRemoved.remove(toBeRemoved[oldIndex])

            database.countersDao().upsertCounter(
                counter.toEntity().copy(scenarioId = scenarioDbId)
            )
        }

        toBeRemoved.forEach { counter ->
            database.countersDao().deleteCounter(counter.name, scenarioDbId)
        }
    }

    private fun RuleEvent.allConditionsForCleanup(): List<String> =
        domainConditions().filterIsInstance<ScreenCondition.Image>().map { it.path }
}

/** Tag for logs. */
private const val TAG = "ScenarioDataSource"
