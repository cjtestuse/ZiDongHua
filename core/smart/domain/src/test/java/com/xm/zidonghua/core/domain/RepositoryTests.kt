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

import android.content.Context
import android.os.Build

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.dao.ConditionDao
import com.xm.zidonghua.core.database.dao.EventDao
import com.xm.zidonghua.core.database.dao.ScenarioDao
import com.xm.zidonghua.core.database.entity.CompleteEventEntity
import com.xm.zidonghua.core.domain.data.ScenarioDataSource
import com.xm.zidonghua.core.domain.model.action.ActionTestsData
import com.xm.zidonghua.core.domain.model.condition.ConditionTestsData
import com.xm.zidonghua.core.domain.model.event.EventTestsData
import com.xm.zidonghua.core.domain.model.scenario.ScenarioTestsData

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.*
import org.mockito.MockitoAnnotations
import org.mockito.Mockito.`when` as mockWhen

import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executors

/** Tests for the [Repository]. */
@ExperimentalCoroutinesApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class RepositoryTests {

    @Mock private lateinit var mockBitmapManager: BitmapRepository

    @Mock private lateinit var mockDatabase: ClickDatabase
    @Mock private lateinit var mockScenarioDao: ScenarioDao
    @Mock private lateinit var mockEventDao: EventDao
    @Mock private lateinit var mockConditionDao: ConditionDao

    /** Object under tests. */
    private lateinit var repository: Repository

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        val mockContext = mock(Context::class.java)
        mockWhen(mockContext.filesDir).thenReturn(File(DATA_FILE_DIR))

        mockWhen(mockDatabase.scenarioDao()).thenReturn(mockScenarioDao)
        mockWhen(mockDatabase.eventDao()).thenReturn(mockEventDao)
        mockWhen(mockDatabase.conditionDao()).thenReturn(mockConditionDao)

        val dataSource = ScenarioDataSource(mockDatabase)
        repository = Repository(dataSource, mockBitmapManager)
        clearInvocations(mockScenarioDao, mockEventDao, mockConditionDao)
    }

    @Test
    fun createScenario() = runTest {
        repository.addScenario(ScenarioTestsData.getNewScenario())
        verify(mockScenarioDao).add(ScenarioTestsData.getNewScenarioEntity())
        Unit
    }

    @Test
    fun deleteScenario() = runTest {
        mockWhen(mockEventDao.getEventsIds(ScenarioTestsData.SCENARIO_ID)).thenReturn(emptyList())
        repository.deleteScenario(Identifier(databaseId = ScenarioTestsData.SCENARIO_ID))

        verify(mockScenarioDao).delete(ScenarioTestsData.SCENARIO_ID)
    }

    @Test
    fun deleteScenario_removedConditions() = runTest {
        val retained = CompleteEventEntity(EventTestsData.getNewImageEventEntity(id = 2, scenarioId = 1),
            emptyList(), listOf(ConditionTestsData.getNewImageConditionEntity(eventId = 2).copy(path = "toto")))
        val removed = retained.copy(conditions = retained.conditions + retained.conditions.single().copy(id = 3, path = "tutu"))
        mockWhen(mockScenarioDao.getCompleteScenario(ScenarioTestsData.SCENARIO_ID)).thenReturn(
            com.xm.zidonghua.core.database.entity.CompleteScenario(ScenarioTestsData.getNewScenarioEntity(), listOf(removed), emptyList()))
        mockWhen(mockEventDao.getAllCompleteEvents()).thenReturn(listOf(retained))
        repository.deleteScenario(Identifier(databaseId = ScenarioTestsData.SCENARIO_ID))

        verify(mockBitmapManager).deleteImageConditionBitmaps(listOf("tutu"))
    }

    @Test
    fun getCompleteImageEventList() = runTest {
        mockWhen(mockEventDao.getCompleteRulesFlow(ScenarioTestsData.SCENARIO_ID)).thenReturn(
            flow {
                emit(listOf(
                    CompleteEventEntity(
                        event = EventTestsData.getNewImageEventEntity(id = EventTestsData.EVENT_ID, scenarioId = EventTestsData.EVENT_SCENARIO_ID),
                        actions = listOf(ActionTestsData.getNewPauseEntity(eventId = EventTestsData.EVENT_ID, priority = 0)),
                        conditions = listOf(ConditionTestsData.getNewImageConditionEntity(eventId = EventTestsData.EVENT_ID))
                    )
                ))
            }
        )

        assertEquals(
            listOf(
                EventTestsData.getNewImageEvent(
                    id = EventTestsData.EVENT_ID,
                    scenarioId = EventTestsData.EVENT_SCENARIO_ID,
                    actions = mutableListOf(ActionTestsData.getNewPause(eventId = EventTestsData.EVENT_ID)),
                    conditions = mutableListOf(ConditionTestsData.getNewImageCondition(eventId = EventTestsData.EVENT_ID))
                ),
            ),
            repository.getRulesFlow(ScenarioTestsData.SCENARIO_ID).first(),
        )
    }

    @Test
    fun getCompleteTriggerEventList() = runTest {
        mockWhen(mockEventDao.getCompleteRulesFlow(ScenarioTestsData.SCENARIO_ID)).thenReturn(
            flow {
                emit(listOf(
                    CompleteEventEntity(
                        event = EventTestsData.getNewTriggerEventEntity(id = EventTestsData.EVENT_ID, scenarioId = EventTestsData.EVENT_SCENARIO_ID),
                        actions = listOf(ActionTestsData.getNewPauseEntity(eventId = EventTestsData.EVENT_ID, priority = 0)),
                        conditions = listOf(ConditionTestsData.getNewTimerReachedConditionEntity(eventId = EventTestsData.EVENT_ID)),
                    )
                ))
            }
        )

        assertEquals(
            listOf(
                EventTestsData.getNewTriggerEvent(
                    id = EventTestsData.EVENT_ID,
                    scenarioId = EventTestsData.EVENT_SCENARIO_ID,
                    actions = mutableListOf(ActionTestsData.getNewPause(eventId = EventTestsData.EVENT_ID)),
                    conditions = mutableListOf(ConditionTestsData.getNewTimerReachedCondition(eventId = EventTestsData.EVENT_ID)),
                ),
            ),
            repository.getRulesFlow(ScenarioTestsData.SCENARIO_ID).first(),
        )
    }

    @Test
    fun `rule loading and observed rule decoding use the supplied background dispatcher`() = runTest {
        val caller = Thread.currentThread()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val events = listOf(CompleteEventEntity(
                EventTestsData.getNewImageEventEntity(scenarioId = ScenarioTestsData.SCENARIO_ID),
                listOf(ActionTestsData.getNewPauseEntity(eventId = EventTestsData.EVENT_ID, priority = 0)),
                emptyList(),
            ))
            mockWhen(mockEventDao.getCompleteRules(ScenarioTestsData.SCENARIO_ID)).thenAnswer {
                org.junit.Assert.assertNotSame(caller, Thread.currentThread())
                events
            }
            mockWhen(mockEventDao.getCompleteRulesFlow(ScenarioTestsData.SCENARIO_ID)).thenReturn(flow {
                org.junit.Assert.assertNotSame(caller, Thread.currentThread())
                emit(events)
            })
            val backgroundRepository = Repository(ScenarioDataSource(mockDatabase), mockBitmapManager, dispatcher)
            val loaded = backgroundRepository.getRules(ScenarioTestsData.SCENARIO_ID)
            assertEquals(1, loaded.size)
            assertEquals(loaded, backgroundRepository.getRulesFlow(ScenarioTestsData.SCENARIO_ID).first())
        }
    }
}

private const val DATA_FILE_DIR = "/toto/titi"
