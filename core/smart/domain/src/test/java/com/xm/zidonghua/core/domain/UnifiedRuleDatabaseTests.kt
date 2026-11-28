package com.xm.zidonghua.core.domain

import android.graphics.Rect
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.entity.CompleteScenario
import com.xm.zidonghua.core.domain.data.ScenarioDataSource
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.WHOLE_SCREEN
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.model.scenario.toDomain
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class UnifiedRuleDatabaseTests {
    @Test fun `scheduled timers preserve their expression through database JSON and copy`()=runTest {
        val database=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),ClickDatabase::class.java).build()
        try {
            val source=ScenarioDataSource(database)
            val eventId=temporary(50)
            val scenario=Scenario(temporary(51),"Schedule",720)
            val timer=TriggerCondition.OnTimerReached(temporary(52),eventId,"Calendar",0,false,"*/15 8-18 * * MON-FRI")
            val pause=com.xm.zidonghua.core.domain.model.action.Pause(temporary(53),eventId,"Wait",0,10)
            val rule=RuleEvent(eventId,scenario.id,"Calendar rule",AND,listOf(pause),listOf(timer),isRepeatInfinite=true)
            assertTrue(timer.isComplete())
            assertFalse(timer.copy(cronExpression="not cron").isComplete())
            val savedId=source.addCompleteScenario(scenario,listOf(rule),emptyList(),{})!!
            val stored=source.getCompleteScenario(savedId)!!
            val json=Json.encodeToString(CompleteScenario.serializer(),stored)
            val restored=Json.decodeFromString(CompleteScenario.serializer(),json)
            val restoredTimer=restored.toDomain().second.single().conditions.single() as TriggerCondition.OnTimerReached
            assertEquals(timer.cronExpression,restoredTimer.cronExpression)
            assertTrue(restoredTimer.isScheduled)
            assertTrue(restoredTimer.isComplete())
            val (copyScenario,copyRules,copyCounters)=restored.toDomain(cleanIds=true)
            val copiedId=source.addCompleteScenario(copyScenario.copy(name="Schedule copy"),copyRules,copyCounters,{})!!
            val copiedTimer=source.getCompleteScenario(copiedId)!!.toDomain().second.single().conditions.single() as TriggerCondition.OnTimerReached
            assertEquals(timer.cronExpression,copiedTimer.cronExpression)
            assertNotEquals(restoredTimer.id,copiedTimer.id)
        } finally { database.close() }
    }
    @Test fun `rule randomization overrides survive database JSON and independent scene copies`() = runTest {
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ClickDatabase::class.java).build()
        try {
            val source = ScenarioDataSource(database)
            val scenario = Scenario(temporary(70), "Overrides", 720, randomize = true)
            val rules = listOf<Boolean?>(null, true, false).mapIndexed { index, override ->
                val owner = temporary(80L + index)
                RuleEvent(owner, scenario.id, "Rule $index", AND,
                    listOf(com.xm.zidonghua.core.domain.model.action.Pause(temporary(90L + index), owner, "Wait", 0, 100)),
                    priority = index, randomize = override)
            }
            val saved = source.addCompleteScenario(scenario, rules, emptyList(), {})!!
            val stored = source.getCompleteScenario(saved)!!
            val decoded = Json.decodeFromString(CompleteScenario.serializer(), Json.encodeToString(CompleteScenario.serializer(), stored))
            assertEquals(listOf(null, true, false), decoded.toDomain().second.map { it.randomize })
            val (copyScene, copyRules, counters) = decoded.toDomain(cleanIds = true)
            val copyId = source.addCompleteScenario(copyScene.copy(name = "Copy"), copyRules, counters, {})!!
            val restored = source.getCompleteScenario(copyId)!!.toDomain()
            assertTrue(restored.first.randomize)
            assertEquals(listOf(null, true, false), restored.second.map { it.randomize })
            assertEquals(listOf(true, true, false), restored.second.map { it.isActionRandomizationEnabled(restored.first.randomize) })
        } finally { database.close() }
    }
    private fun temporary(id:Long)=Identifier(id=id,asTemporary=true)
    @Test fun `database save copy and JSON preserve mixed conditions order and click references`()=runTest {
        val database=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),ClickDatabase::class.java).build()
        try {
            val source=ScenarioDataSource(database)
            val eventId=temporary(10)
            val image=ScreenCondition.Image(temporary(12),eventId,"Image",80,true,1,"image.png",Rect(0,0,20,20),WHOLE_SCREEN)
            val conditions=listOf(
                TriggerCondition.OnTimerReached(temporary(11),eventId,"Timer",500,true),image,
                TriggerCondition.OnCounterCountReached(temporary(13),eventId,"Counter","n",ComparisonOperation.GREATER_OR_EQUALS,CounterOperationValue.Number(0.0)))
            val click=Click(temporary(14),eventId,"Click",0,1,Click.PositionType.ON_DETECTED_CONDITION,clickOnConditionId=image.id)
            val scenario=Scenario(temporary(20),"Original",720)
            val rule=RuleEvent(eventId,scenario.id,"Mixed",AND,listOf(click),conditions,cooldownMs=1500)
            val originalId=source.addCompleteScenario(scenario,listOf(rule),listOf(Counter("n",0.0,scenario.id)),{})!!
            val original=source.getCompleteScenario(originalId)!!
            val restored=original.toDomain().second.single() as RuleEvent
            assertEquals(listOf("Timer","Image","Counter"),restored.conditions.map { it.name })
            assertEquals(1500,restored.cooldownMs)
            assertTrue(restored.isComplete())
            assertEquals(restored.conditions[1].id,(restored.actions.single() as Click).clickOnConditionId)
            val json=Json.encodeToString(CompleteScenario.serializer(),original)
            assertEquals(original,Json.decodeFromJsonElement<com.xm.zidonghua.core.database.entity.CompleteScenario>(Json.parseToJsonElement(json).jsonObject))
            val (copyScenario,copyRules,copyCounters)=original.toDomain(cleanIds=true)
            val copiedId=source.addCompleteScenario(copyScenario.copy(name="Copy"),copyRules,copyCounters,{})!!
            val copied=source.getCompleteScenario(copiedId)!!.toDomain().second.single() as RuleEvent
            assertEquals(restored.conditions.map { it.name },copied.conditions.map { it.name })
            assertNotEquals(restored.id,copied.id)
            assertNotEquals(restored.conditions[1].id,copied.conditions[1].id)
            assertEquals(copied.conditions[1].id,(copied.actions.single() as Click).clickOnConditionId)
            assertTrue(copied.isComplete())
            source.deleteScenario(Identifier(databaseId=copiedId),{})
            assertNull(source.getCompleteScenario(copiedId))
            assertNotNull(source.getCompleteScenario(originalId))
        } finally { database.close() }
    }
    @Test fun `direct rules repetition and duration survive save update JSON and copy`()=runTest {
        val database=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),ClickDatabase::class.java).build()
        try {
            val source=ScenarioDataSource(database)
            val eventId=temporary(10)
            val scenario=Scenario(temporary(20),"Direct",720,maxDurationMin=12,isDurationInfinite=false)
            val click=Click(temporary(14),eventId,"Click",0,1,Click.PositionType.USER_SELECTED,
                android.graphics.Point(10,20),repeatCount=7,repeatDelayMs=125)
            val swipe=com.xm.zidonghua.core.domain.model.action.Swipe(temporary(15),eventId,"Swipe",1,200,
                android.graphics.Point(10,20),android.graphics.Point(30,40),repeatCount=3,isRepeatInfinite=true,repeatDelayMs=40)
            val rule=RuleEvent(eventId,scenario.id,"Direct",AND,listOf(click,swipe),repeatCount=9,cooldownMs=2000)
            val originalId=source.addCompleteScenario(scenario,listOf(rule),emptyList(),{})!!
            val stored=source.getCompleteScenario(originalId)!!
            val (restoredScene,restoredRules,_)=stored.toDomain()
            val restored=restoredRules.single() as RuleEvent
            assertEquals(12,restoredScene.maxDurationMin);assertFalse(restoredScene.isDurationInfinite)
            assertTrue(restored.conditions.isEmpty());assertEquals(9,restored.repeatCount);assertFalse(restored.isRepeatInfinite)
            assertEquals(7,(restored.actions[0] as Click).repeatCount);assertEquals(125,(restored.actions[0] as Click).repeatDelayMs)
            assertTrue((restored.actions[1] as com.xm.zidonghua.core.domain.model.action.Swipe).isRepeatInfinite)
            val json=Json.encodeToString(CompleteScenario.serializer(),stored)
            val decoded=Json.decodeFromJsonElement<com.xm.zidonghua.core.database.entity.CompleteScenario>(Json.parseToJsonElement(json).jsonObject)
            assertEquals(stored,decoded)
            val (copyScene,copyRules,copyCounters)=decoded.toDomain(cleanIds=true)
            val copyId=source.addCompleteScenario(copyScene,copyRules,copyCounters,{})!!
            val copy=source.getCompleteScenario(copyId)!!.toDomain()
            assertEquals(12,copy.first.maxDurationMin);assertEquals(9,(copy.second.single() as RuleEvent).repeatCount)
            assertNotEquals(restored.id,copy.second.single().id)
            assertTrue(source.updateScenario(restoredScene.copy(maxDurationMin=18),listOf(restored.copy(isRepeatInfinite=true)),emptyList(),{}))
            val updated=source.getCompleteScenario(originalId)!!.toDomain()
            assertEquals(18,updated.first.maxDurationMin);assertTrue((updated.second.single() as RuleEvent).isRepeatInfinite)
            assertFalse(source.updateScenario(updated.first.copy(maxDurationMin=0),updated.second,emptyList(),{}))
            assertEquals(18,source.getCompleteScenario(originalId)!!.toDomain().first.maxDurationMin)
        } finally { database.close() }
    }

}
