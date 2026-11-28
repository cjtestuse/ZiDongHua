package com.xm.zidonghua.core.database

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.database.di.SmartDatabaseModule
import com.xm.zidonghua.core.database.entity.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29], application=Application::class)
class UnifiedDatabaseCreationTests {
    @Test fun `recorded payload larger than the default cursor window survives reopening and relation queries`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        context.deleteDatabase("unified_automation")
        val payload = "x".repeat(4 * 1024 * 1024)
        var database = SmartDatabaseModule.providesClickDatabase(context)
        try {
            val scenario = database.scenarioDao().add(ScenarioEntity(0, "Large recording", 720))
            val event = database.eventDao().addEvents(listOf(EventEntity(0, scenario, "Recorded", 1, 0))).single()
            database.actionDao().addActions(listOf(ActionEntity(
                id = 0, eventId = event, name = "Timeline", type = ActionType.TOUCH, payload = payload,
            )))
            database.close()
            database = SmartDatabaseModule.providesClickDatabase(context)
            assertEquals(payload, database.eventDao().getCompleteRules(scenario).single().actions.single().action.payload)
            assertEquals(payload, database.actionDao().getCompleteActions(event).single().action.payload)
            assertEquals(payload, database.scenarioDao().getCompleteScenario(scenario)!!.events.single().actions.single().action.payload)
        } finally {
            database.close()
            context.deleteDatabase("unified_automation")
        }
    }

    @Test
    @Config(sdk = [24, 29])
    fun `current database opens independently and reopens without touching the old file`() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Application>()
        context.deleteDatabase("unified_automation")
        val old=context.getDatabasePath("click_database")
        old.parentFile!!.mkdirs()
        val sentinel="private legacy data".toByteArray()
        old.writeBytes(sentinel)
        var database=SmartDatabaseModule.providesClickDatabase(context)
        try {
            val id=database.scenarioDao().add(ScenarioEntity(0,"Current",720,maxDurationMin=17,isDurationInfinite=false))
            val eventId=database.eventDao().addEvents(listOf(EventEntity(0,id,"Direct",0,0,repeatCount=8,isRepeatInfinite=false))).single()
            database.close()
            database=SmartDatabaseModule.providesClickDatabase(context)
            val complete=database.scenarioDao().getCompleteScenario(id)!!
            assertEquals(17,complete.scenario.maxDurationMin)
            assertFalse(complete.scenario.isDurationInfinite)
            assertEquals(eventId,complete.events.single().event.id)
            assertEquals(8,complete.events.single().event.repeatCount)
            assertTrue(complete.events.single().conditions.isEmpty())
            assertArrayEquals(sentinel,old.readBytes())
        } finally {
            database.close();context.deleteDatabase("unified_automation");old.delete()
        }
    }
}
