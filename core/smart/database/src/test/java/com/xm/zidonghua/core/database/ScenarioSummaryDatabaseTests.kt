package com.xm.zidonghua.core.database

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.database.entity.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ScenarioSummaryDatabaseTests {
    @Test fun `summary counts unified rules while retaining empty scenarios and settings`() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), ClickDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = database.scenarioDao()
            val fullId = dao.add(ScenarioEntity(0, "Full", 640, computeRate=12.5, randomize=true, keepScreenOn=true))
            val emptyId = dao.add(ScenarioEntity(0, "Empty", 500))
            database.eventDao().addEvents(listOf(EventEntity(0, fullId, "Screen", 0, 0),
                EventEntity(0, fullId, "Trigger", 0, 1)))
            dao.addScenarioStats(ScenarioStatsEntity(0, fullId, 1234, 7))
            val result = dao.getScenarioSummaries().first()
            assertEquals(2, result.size)
            val full = result.first { it.scenario.id == fullId }
            assertEquals(2, full.eventCount)
            assertEquals(7L, full.startCount)
            assertEquals(12.5, full.scenario.computeRate, 0.0)
            assertTrue(full.scenario.keepScreenOn)
            assertTrue(full.scenario.randomize)
            val empty = result.first { it.scenario.id == emptyId }
            assertEquals(0, empty.eventCount)
            assertNull(empty.startCount)
            dao.delete(fullId)
            assertEquals(listOf(emptyId), dao.getScenarioSummaries().first().map { it.scenario.id })
        } finally { database.close() }
    }
    @Test fun `creation timestamp survives edit usage summaries and complete backup data`() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(),ClickDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao=database.scenarioDao()
            val initial=ScenarioEntity(0,"Original",640,createdAtMs=123456789L)
            val id=dao.add(initial)
            dao.update(initial.copy(id=id,name="Renamed",detectionQuality=800))
            dao.markAsUsed(id,999999999L)
            assertEquals(123456789L,dao.getScenario(id)!!.scenario.createdAtMs)
            assertEquals(123456789L,dao.getScenarioSummaries().first().single().scenario.createdAtMs)
            assertEquals(123456789L,dao.getCompleteScenario(id)!!.scenario.createdAtMs)
        } finally {database.close()}
    }

}
