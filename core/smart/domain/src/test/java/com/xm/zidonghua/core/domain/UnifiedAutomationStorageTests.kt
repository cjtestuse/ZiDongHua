package com.xm.zidonghua.core.domain

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.entity.*
import com.xm.zidonghua.core.domain.data.ScenarioDataSource
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.action.mapper.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.core.domain.model.scenario.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class UnifiedAutomationStorageTests {
    private fun id(value: Long) = Identifier(tempId = value)
    private val eventId = id(10)
    private val timer = TriggerCondition.OnTimerReached(id(11), eventId, "Timer", 500, false)
    private val conditionSet = ConditionSet(listOf(timer))
    private val pause = Pause(id(12), eventId, "Pause", 0, 25)
    private val branch = ConditionalActionGroup(id(13), eventId, "Branch", conditionSet = conditionSet,
        thenActions = listOf(pause), elseActions = listOf(pause.copy(id = id(14))))
    private val touch = Touch(id(15), eventId, "Touch", gesture = TouchGesture(listOf(
        TouchStroke(0, listOf(TouchPoint(0, 10f, 20f), TouchPoint(600, 10f, 20f))),
        TouchStroke(1, listOf(TouchPoint(100, 80f, 90f), TouchPoint(200, 80f, 90f))),
        TouchStroke(2, listOf(TouchPoint(300, 80f, 90f), TouchPoint(400, 80f, 90f))),
    )), repeatCount = 2, repeatDelayMs = 50)

    @Test fun `new actions and rule repetition survive SQL JSON copy and edit`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ClickDatabase::class.java).build()
        try {
            val source = ScenarioDataSource(db)
            val scene = Scenario(id(1), "Unified", 720, executionCount = 7, isExecutionInfinite = true)
            val wait = WaitCondition(id(16), eventId, "Wait", conditionSet = conditionSet, timeoutMs = 2000)
            val rule = RuleEvent(eventId, scene.id, "Rule", AND, listOf(touch, wait, branch), repeatCount = 3,
                actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.UNTIL, endConditions = conditionSet))
            assertTrue(rule.isComplete())
            val saved = source.addCompleteScenario(scene, listOf(rule), emptyList(), {})!!
            val stored = source.getCompleteScenario(saved)!!
            val decoded = Json.decodeFromString(CompleteScenario.serializer(), Json.encodeToString(CompleteScenario.serializer(), stored))
            val (restoredScene, restoredRules, _) = decoded.toDomain()
            assertEquals(7, restoredScene.executionCount)
            assertTrue(restoredScene.isExecutionInfinite)
            val restored = restoredRules.single() as RuleEvent
            assertEquals(touch.gesture, (restored.actions[0] as Touch).gesture)
            assertEquals(2, (restored.actions[0] as Touch).repeatCount)
            assertEquals(2000L, (restored.actions[1] as WaitCondition).timeoutMs)
            assertEquals(1, (restored.actions[2] as ConditionalActionGroup).elseActions.size)
            assertEquals(ActionGroupRepeatMode.UNTIL, restored.actionGroupRepetition.mode)
            assertEquals(3, restored.repeatCount)
            assertTrue(restored.isComplete())
            assertTrue(restored.actions.all { it.eventId == restored.id })
            val (copyScene, copyRules, copyCounters) = decoded.toDomain(cleanIds = true)
            val copiedId = source.addCompleteScenario(copyScene.copy(name = "Copy"), copyRules, copyCounters, {})!!
            assertEquals(7, source.getCompleteScenario(copiedId)!!.scenario.executionCount)
            assertTrue(source.getCompleteScenario(copiedId)!!.scenario.isExecutionInfinite)
            val copied = source.getCompleteScenario(copiedId)!!.toDomain().second.single() as RuleEvent
            assertNotEquals(restored.id, copied.id)
            assertEquals(touch.gesture, (copied.actions[0] as Touch).gesture)
            assertTrue(copied.isComplete())
            val edited = restored.copy(actions = restored.actions.map { if (it is WaitCondition) it.copy(timeoutMs = 4000) else it })
            assertTrue(source.updateScenario(restoredScene, listOf(edited), emptyList(), {}))
            assertEquals(4000L, (source.getCompleteScenario(saved)!!.toDomain().second.single().actions[1] as WaitCondition).timeoutMs)
        } finally { db.close() }
    }

    @Test fun `a nested branch cannot be saved or silently flattened`() {
        assertTrue(branch.isComplete())
        assertFalse(branch.copy(thenActions = listOf(branch)).isComplete())
        assertFalse(branch.copy(elseActions = listOf(branch)).isComplete())
        assertFalse(branch.copy(thenActions = emptyList()).isComplete())
        assertFalse(branch.copy(conditionSet = ConditionSet()).isComplete())
    }

    @Test fun `wait and repetition reject invalid configuration`() {
        val wait = WaitCondition(id(20), eventId, "Wait", conditionSet = conditionSet)
        assertTrue(wait.isComplete())
        assertFalse(wait.copy(timeoutMs = 0).isComplete())
        assertFalse(wait.copy(checkIntervalMs = 0).isComplete())
        assertFalse(wait.copy(conditionSet = ConditionSet()).isComplete())
        assertTrue(ActionGroupRepetition().isComplete())
        assertFalse(ActionGroupRepetition(ActionGroupRepeatMode.COUNT, 0).isComplete())
        assertFalse(ActionGroupRepetition(ActionGroupRepeatMode.UNTIL).isComplete())
        assertTrue(ActionGroupRepetition(ActionGroupRepeatMode.UNTIL, endConditions = conditionSet).isComplete())
        assertFalse(touch.copy(gesture = TouchGesture(emptyList())).isComplete())
    }

    @Test fun `conditional payload rejects nested markers even if imported directly`() {
        val nested = CompleteActionEntity(branch.toEntity(), emptyList(), emptyList())
        val invalid = branch.toEntity().copy(payload = AutomationPayloadCodec.encode(AutomationActionPayload(
            thenActions = listOf(nested))))
        assertThrows(IllegalArgumentException::class.java) { CompleteActionEntity(invalid, emptyList(), emptyList()).toDomain() }
    }

    @Test fun `rule references inside a branch resolve on insert save and scene copy`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ClickDatabase::class.java).build()
        try {
            val source = ScenarioDataSource(db)
            val scene = Scenario(id(1), "References", 720)
            val target = RuleEvent(id(40), scene.id, "Target", AND, listOf(pause.copy(eventId = id(40))))
            val toggle = ToggleEvent(id(41), eventId, "Enable", 0, eventToggles = listOf(
                com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle(id(42), id(41), target.id, ToggleEvent.ToggleType.ENABLE)))
            val rule = RuleEvent(eventId, scene.id, "Branch", AND, listOf(branch.copy(thenActions = listOf(toggle))))
            val savedId = source.addCompleteScenario(scene, listOf(rule, target), emptyList(), {})!!
            val stored = source.getCompleteScenario(savedId)!!
            val original = stored.toDomain()
            fun referenced(rules: List<RuleEvent>) = ((rules.first().actions.single() as ConditionalActionGroup).thenActions.single() as ToggleEvent).eventToggles.single().targetEventId
            assertEquals(original.second[1].id, referenced(original.second))
            assertTrue(source.updateScenario(original.first, original.second, emptyList(), {}))
            val copy = stored.toDomain(true)
            val copyId = source.addCompleteScenario(copy.first.copy(name = "Copy"), copy.second, emptyList(), {})!!
            val copied = source.getCompleteScenario(copyId)!!.toDomain().second
            assertEquals(copied[1].id, referenced(copied))
            assertNotEquals(referenced(original.second), referenced(copied))
        } finally { db.close() }
    }

    @Test fun `inline identities remain stable on save and are regenerated for scene copies`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ClickDatabase::class.java).build()
        try {
            val source = ScenarioDataSource(db)
            val scene = Scenario(id(1), "Identity", 720)
            val rule = RuleEvent(eventId, scene.id, "Rule", AND, listOf(branch),
                actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.UNTIL, endConditions = conditionSet))
            val saved = source.addCompleteScenario(scene, listOf(rule), emptyList(), {})!!
            val original = source.getCompleteScenario(saved)!!.toDomain()
            val group = original.second.single().actions.single() as ConditionalActionGroup
            val childId = group.thenActions.single().id
            val conditionId = group.conditionSet.conditions.single().id
            assertTrue(childId.tempId!! < 0); assertTrue(conditionId.tempId!! < 0)
            assertNotEquals(group.id, childId)
            assertTrue(source.updateScenario(original.first, original.second, emptyList(), {}))
            val savedAgain = source.getCompleteScenario(saved)!!
            val sameGroup = savedAgain.toDomain().second.single().actions.single() as ConditionalActionGroup
            assertEquals(childId, sameGroup.thenActions.single().id)
            assertEquals(conditionId, sameGroup.conditionSet.conditions.single().id)
            val copied = savedAgain.toDomain(true)
            val copiedId = source.addCompleteScenario(copied.first, copied.second, copied.third, {})!!
            val copiedGroup = source.getCompleteScenario(copiedId)!!.toDomain().second.single().actions.single() as ConditionalActionGroup
            assertNotEquals(childId, copiedGroup.thenActions.single().id)
            assertNotEquals(conditionId, copiedGroup.conditionSet.conditions.single().id)
        } finally { db.close() }
    }
    @Test fun `inline images remain owned across copying editing and deleting the final reference`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ClickDatabase::class.java).build()
        try {
            val source = ScenarioDataSource(db)
            val bitmaps = org.mockito.Mockito.mock(com.xm.zidonghua.core.bitmaps.BitmapRepository::class.java)
            val repository = Repository(source, bitmaps)
            val scene = Scenario(id(1), "Assets", 720)
            val image = ScreenCondition.Image(id(21), eventId, "Capture", 80, true, 0,
                "Condition_21.png", android.graphics.Rect(0, 0, 10, 10), com.xm.zidonghua.core.domain.model.IN_AREA, android.graphics.Rect(0, 0, 10, 10))
            val set = ConditionSet(listOf(image))
            val wait = WaitCondition(id(22), eventId, "Wait", conditionSet = set)
            val rule = RuleEvent(eventId, scene.id, "Rule", AND, listOf(wait, branch.copy(conditionSet = set)),
                actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.UNTIL, endConditions = set))
            val saved = source.addCompleteScenario(scene, listOf(rule), emptyList(), {})!!
            assertEquals(3, repository.allConditions.first().filterIsInstance<ScreenCondition.Image>().size)
            assertEquals(4, repository.allActions.first().size)
            val copied = repository.addScenarioCopy(saved, "Copy")!!
            assertEquals(6, source.getImageConditionPathUsageCount(image.path))
            val original = source.getCompleteScenario(saved)!!.toDomain()
            assertTrue(repository.updateScenario(original.first, emptyList(), emptyList()))
            org.mockito.Mockito.verifyNoInteractions(bitmaps)
            assertEquals(3, source.getImageConditionPathUsageCount(image.path))
            repository.deleteScenario(Identifier(databaseId = copied))
            org.mockito.Mockito.verify(bitmaps).deleteImageConditionBitmaps(listOf(image.path))
            assertEquals(0, source.getImageConditionPathUsageCount(image.path))
        } finally { db.close() }
    }

    @Test fun `inline payload cannot hide unrelated children or ambiguous identities`() {
        val wait = WaitCondition(id(20),eventId,"Wait",conditionSet=conditionSet).toEntity()
        val payload = AutomationPayloadCodec.decode(wait.payload!!)
        val ignoredChild = CompleteActionEntity(pause.toEntity(),emptyList(),emptyList())
        val hidden = wait.copy(payload=AutomationPayloadCodec.encode(payload.copy(thenActions=listOf(ignoredChild))))
        assertThrows(IllegalArgumentException::class.java) { CompleteActionEntity(hidden,emptyList(),emptyList()).toDomain() }
        val invalidIds = wait.copy(payload=AutomationPayloadCodec.encode(payload.copy(conditionSet=payload.conditionSet.copy(
            conditions=payload.conditionSet.conditions.map { it.copy(id=1) }))))
        assertThrows(IllegalArgumentException::class.java) { CompleteActionEntity(invalidIds,emptyList(),emptyList()).toDomain() }
    }

}
