package com.xm.zidonghua.core.domain.timing

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.domain.data.ScenarioDataSource
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=android.app.Application::class)
class TimingAtomicSaveTests {
    private fun temp(n:Long)=Identifier(id=n,asTemporary=true)
    private suspend fun add(source:ScenarioDataSource,n:Long):TimingScene {
        val scene=Scenario(temp(n),"Scene $n",720)
        val rule=RuleEvent(temp(n+100),scene.id,"Rule",AND,listOf(Pause(temp(n+200),temp(n+100),"Wait",0,100)))
        val saved=source.addCompleteScenario(scene,listOf(rule),emptyList(),{})!!
        val (s,r,c)=source.getCompleteScenario(saved)!!.toDomain()
        return TimingScene(s,r,c)
    }
    @Test fun `related scenes commit together and tolerate statistics changes`()=runTest {
        val db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),ClickDatabase::class.java).build()
        try {
            val source=ScenarioDataSource(db);val a=add(source,1);val b=add(source,2)
            source.markAsUsed(b.scenario.id.databaseId)
            val edits=listOf(a.copy(scenario=a.scenario.copy(name="A")),b.copy(scenario=b.scenario.copy(name="B")))
            assertTrue(source.updateConfigurations(edits,listOf(b.frozen()),{}))
            assertEquals("A",source.getCompleteScenario(a.scenario.id.databaseId)!!.toDomain().first.name)
            assertEquals("B",source.getCompleteScenario(b.scenario.id.databaseId)!!.toDomain().first.name)
        } finally {db.close()}
    }
    @Test fun `stale child rejects the entire save before any parent write`()=runTest {
        val db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),ClickDatabase::class.java).build()
        try {
            val source=ScenarioDataSource(db);val a=add(source,1);val b=add(source,2)
            assertTrue(source.updateScenario(b.scenario.copy(name="External edit"),b.rules,b.counters,{}))
            assertFalse(source.updateConfigurations(listOf(a.copy(scenario=a.scenario.copy(name="Must not save")),b),listOf(b.frozen()),{}))
            assertEquals(a.scenario.name,source.getCompleteScenario(a.scenario.id.databaseId)!!.toDomain().first.name)
            assertEquals("External edit",source.getCompleteScenario(b.scenario.id.databaseId)!!.toDomain().first.name)
        } finally {db.close()}
    }
    @Test fun `failure in the second scene rolls back first scene and skips resource cleanup`()=runTest {
        val db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),ClickDatabase::class.java).build()
        try {
            val source=ScenarioDataSource(db);val a=add(source,1);val b=add(source,2)
            var cleanup=false
            val invalid=b.copy(rules=b.rules.map{it.copy(actions=listOf((it.actions.single() as Pause).copy(pauseDuration=null)))})
            assertFalse(source.updateConfigurations(listOf(a.copy(scenario=a.scenario.copy(name="Must roll back")),invalid),listOf(b.frozen())) {cleanup=true})
            assertFalse(cleanup)
            assertEquals(a.scenario.name,source.getCompleteScenario(a.scenario.id.databaseId)!!.toDomain().first.name)
        } finally {db.close()}
    }
}
