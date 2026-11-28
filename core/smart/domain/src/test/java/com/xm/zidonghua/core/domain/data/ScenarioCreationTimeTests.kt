package com.xm.zidonghua.core.domain.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.entity.ScenarioEntity
import com.xm.zidonghua.core.domain.Repository
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class)
class ScenarioCreationTimeTests {
    @Test fun `a scene copy gets its own creation time while its source keeps its original time`()=runBlocking {
        val database=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(),ClickDatabase::class.java).allowMainThreadQueries().build()
        try {
            val sourceId=database.scenarioDao().add(ScenarioEntity(0,"Source",640,createdAtMs=123L))
            val repository=Repository(ScenarioDataSource(database),mockk(relaxed=true))
            val before=System.currentTimeMillis()
            val copiedId=requireNotNull(repository.addScenarioCopy(sourceId,"Copy"))
            val copied=requireNotNull(database.scenarioDao().getScenario(copiedId))
            assertEquals("Copy",copied.scenario.name)
            assertTrue(copied.scenario.createdAtMs in before..System.currentTimeMillis())
            assertEquals(123L,database.scenarioDao().getScenario(sourceId)!!.scenario.createdAtMs)
            assertNotEquals(sourceId,copiedId)
        } finally {database.close()}
    }
}
