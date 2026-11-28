package com.xm.zidonghua.core.database

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.database.dao.ScenarioDao
import com.xm.zidonghua.core.database.entity.ScenarioEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ScenarioUsageDatabaseTests {
    private fun withDatabase(block: suspend (ScenarioDao) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(), ClickDatabase::class.java,
        ).allowMainThreadQueries().build()
        try { block(database.scenarioDao()) } finally { database.close() }
    }

    @Test
    fun `late usage update for missing scenario is ignored`() = withDatabase { dao ->
        dao.markAsUsed(99, 123)
        assertNull(dao.getScenarioStats(99))
    }

    @Test
    fun `usage count and timestamp update for an existing scenario`() = withDatabase { dao ->
        val id = dao.add(ScenarioEntity(0, "Existing", 640))
        dao.markAsUsed(id, 100)
        dao.markAsUsed(id, 200)
        val stats = requireNotNull(dao.getScenarioStats(id))
        assertEquals(2L, stats.startCount)
        assertEquals(200L, stats.lastStartTimestampMs)
    }

    @Test
    fun `deleted tutorial is not recreated by late usage update`() = withDatabase { dao ->
        val id = dao.add(ScenarioEntity(0, "Tutorial", 640))
        dao.markAsUsed(id, 100)
        dao.delete(id)
        dao.markAsUsed(id, 200)
        assertFalse(dao.scenarioExists(id))
        assertNull(dao.getScenarioStats(id))
    }

    @Test
    fun `concurrent deletion and usage update never orphan statistics`() = withDatabase { dao ->
        repeat(20) {
            val id = dao.add(ScenarioEntity(0, "Tutorial", 640))
            coroutineScope {
                listOf(
                    async(Dispatchers.IO) { dao.markAsUsed(id, 100) },
                    async(Dispatchers.IO) { dao.delete(id) },
                ).awaitAll()
            }
            assertFalse(dao.scenarioExists(id))
            assertNull(dao.getScenarioStats(id))
        }
    }
}
