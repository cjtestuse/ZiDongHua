package com.xm.zidonghua.feature.smart.config.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class UnifiedRecordingEditionTests {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val scene=Scenario(Identifier(databaseId=1),"Scene",720)
    private fun id(n:Long)=Identifier(databaseId=n)
    private val rule=RuleEvent(id(2),scene.id,"Original",AND,listOf(Pause(id(3),id(2),"Pause",0,20)),
        listOf(TriggerCondition.OnTimerReached(id(4),id(2),"Timer",200,true)),repeatCount=7,cooldownMs=500)
    private suspend fun edition():EditionRepository {
        val repository=mockk<IRepository>(relaxed=true) {
            coEvery {getScenario(1)} returns scene
            coEvery {getRules(1)} returns listOf(rule)
            coEvery {getCounters(1)} returns emptyList()
        }
        return EditionRepository(repository,mockk(relaxed=true)).also { assertTrue(it.startEdition(1)) }
    }
    @Test fun `recording rules inserts at first gap and cancellation restores order despite mutable normalization`()=runTest {
        val edition=edition()
        val draft=edition.recordingDraft(context,true,0)
        draft.insert(null) { Pause(edition.editedItemsBuilder.newActionIdentifier(),it.id,"Recorded",0,10) }
        val added=edition.editionState.getAllEditedEvents().first() as RuleEvent
        assertTrue(added.conditions.isEmpty());assertEquals(1,added.repeatCount)
        assertEquals("Original",edition.editionState.getAllEditedEvents().last().name)
        draft.cancel()
        assertFalse(edition.canUndoRules.value)
        assertEquals(0,(edition.editionState.getAllEditedEvents().single() as RuleEvent).priority)
        assertEquals(listOf(id(2)),edition.editionState.getAllEditedEvents().map { it.id })
    }
    @Test fun `recording in edited rule preserves parent config and only changes its action draft`()=runTest {
        val edition=edition();edition.startEventEdition(rule)
        val draft=edition.recordingDraft(context,false,0)
        draft.insert(80) { Pause(edition.editedItemsBuilder.newActionIdentifier(),it.id,"Recorded",0,10) }
        val result=edition.editionState.getEditedEvent() as RuleEvent
        assertEquals(rule.copy(actions=result.actions),result)
        assertEquals(3,result.actions.size)
        draft.cancel();assertEquals(rule,edition.editionState.getEditedEvent())
    }
    @Test fun `inline condition and branch editing preserve enclosing action and rule drafts`()=runTest {
        val edition=edition();edition.startEventEdition(rule)
        val group=edition.editedItemsBuilder.createNewConditionalGroup(context)
        edition.startActionEdition(group)
        edition.pushInlineEditor(rule.copy(actions=emptyList(),conditions=emptyList()))
        assertTrue(edition.isInlineEditor)
        val condition=edition.editedItemsBuilder.createNewOnTimerReached(context).copy(durationMs=300)
        edition.updateConditionsOrder(listOf(condition))
        val inline=edition.popInlineEditor()
        assertEquals(listOf(condition),inline.conditions)
        assertEquals(group,edition.editionState.getEditedAction<Action>())
        assertEquals(rule,edition.editionState.getEditedEvent())
        assertFalse(edition.isInlineEditor)
    }
    @Test fun `nested wait editing returns to branch actions and then enclosing group`()=runTest {
        val edition=edition();edition.startEventEdition(rule)
        val group=edition.editedItemsBuilder.createNewConditionalGroup(context)
        edition.startActionEdition(group)
        edition.pushInlineEditor(rule.copy(actions=emptyList()))
        val wait=edition.editedItemsBuilder.createNewWaitCondition(context)
        edition.startActionEdition(wait)
        edition.pushInlineEditor(rule.copy(actions=emptyList(),conditions=emptyList()))
        edition.updateConditionsOrder(listOf(rule.conditions.single()))
        val conditions=edition.popInlineEditor().conditions
        assertEquals(wait,edition.editionState.getEditedAction<Action>())
        edition.updateEditedAction(wait.copy(conditionSet=ConditionSet(conditions)))
        edition.upsertEditedAction()
        val actions=edition.popInlineEditor().actions
        assertEquals(1,actions.size);assertTrue(actions.single() is WaitCondition)
        assertEquals(group,edition.editionState.getEditedAction<Action>())
        assertFalse(edition.isInlineEditor)
    }

    @Test fun `copy edit cancellation does not insert and completion follows moved source`()=runTest {
        val edition=edition()
        val copy=edition.editedItemsBuilder.createNewRuleFrom(rule)
        edition.startEventEdition(copy)
        assertEquals(listOf(rule), edition.editionState.getAllEditedEvents())
        edition.stopEventEdition()
        assertEquals(listOf(rule), edition.editionState.getAllEditedEvents())
        val other=rule.copy(id=id(81), name="Other")
        edition.updateRulesOrder(listOf(other,rule))
        edition.startEventEdition(copy.copy(name="Edited copy"))
        assertTrue(edition.insertEditedRuleAfter(rule.id))
        val result=edition.editionState.getAllEditedEvents()
        assertEquals(listOf(other.id,rule.id,copy.id),result.map { it.id })
        assertEquals(listOf(0,1,2),result.map { it.priority })
        assertEquals("Edited copy",result.last().name)
        assertNotEquals(rule.actions.single().id,result.last().actions.single().id)
        assertEquals(copy.id,result.last().actions.single().eventId)
    }
    @Test fun `copied action only commits on completion and missing source cancels safely`()=runTest {
        val edition=edition();edition.startEventEdition(rule)
        val source=rule.actions.single()
        val copy=edition.editedItemsBuilder.createNewActionFrom(source)
        edition.startActionEdition(copy)
        edition.stopActionEdition()
        assertEquals(rule.actions,edition.editionState.getEditedEventActions<Action>())
        edition.startActionEdition(copy)
        assertTrue(edition.insertEditedActionAfter(source.id))
        assertEquals(listOf(source.id,copy.id),edition.editionState.getEditedEventActions<Action>()!!.map { it.id })
        val abandoned=edition.editedItemsBuilder.createNewActionFrom(source)
        edition.startActionEdition(abandoned)
        edition.updateActionsOrder(listOf(copy))
        assertFalse(edition.insertEditedActionAfter(source.id))
        assertEquals(listOf(copy.id),edition.editionState.getEditedEventActions<Action>()!!.map { it.id })
    }

    @Test fun `branch debug insertion edits the child list while preserving surrounding root actions`() {
        val a=Pause(id(11),rule.id,"A",0,10);val b=a.copy(id=id(12),name="B",priority=1)
        val inserted=a.copy(id=id(13),name="Inserted")
        val group=ConditionalActionGroup(id(14),rule.id,"Branch",conditionSet=ConditionSet(rule.conditions),thenActions=listOf(a,b))
        val event=rule.copy(actions=listOf(group,rule.actions.single()))
        val current=com.xm.zidonghua.core.processing.domain.RuleDebugState(event,initialized=true,
            phase=com.xm.zidonghua.core.processing.domain.RuleDebugPhase.ACTIONS,branchSelection=true,branchIndex=1)
        val (actions,pending)=com.xm.zidonghua.feature.smart.config.ui.debug.buildRuleDebugEdit(current,
            com.xm.zidonghua.core.processing.domain.RuleDebugEdit.BEFORE,listOf(inserted))
        assertEquals(2,actions.size)
        assertEquals(listOf(a.id,inserted.id,b.id),(actions[0] as ConditionalActionGroup).thenActions.map { it.id })
        assertEquals(rule.actions.single(),actions[1]);assertEquals(inserted.id,pending)
    }

    @Test fun `copying branch conditions remaps its detected click and repeats end conditions independently`()=runTest {
        val edition=edition();edition.startEventEdition(rule)
        val image=com.xm.zidonghua.core.domain.model.condition.ScreenCondition.Image(id(30),rule.id,"Image",80,true,10,
            "local.png",android.graphics.Rect(0,0,10,10),com.xm.zidonghua.core.domain.model.WHOLE_SCREEN)
        val click=Click(id(31),rule.id,"Click",0,10,Click.PositionType.ON_DETECTED_CONDITION,clickOnConditionId=image.id)
        val group=ConditionalActionGroup(id(32),rule.id,"Branch",conditionSet=ConditionSet(listOf(image)),thenActions=listOf(click))
        val copy=edition.editedItemsBuilder.createNewActionFrom(group) as ConditionalActionGroup
        assertNotEquals(group.id,copy.id);assertNotEquals(image.id,copy.conditionSet.conditions.single().id)
        assertEquals(copy.conditionSet.conditions.single().id,(copy.thenActions.single() as Click).clickOnConditionId)
        assertTrue(copy.isComplete())
        val repeated=rule.copy(actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.UNTIL,endConditions=ConditionSet(rule.conditions)))
        val ruleCopy=edition.editedItemsBuilder.createNewRuleFrom(repeated)
        assertNotEquals(repeated.actionGroupRepetition.endConditions.conditions.single().id,ruleCopy.actionGroupRepetition.endConditions.conditions.single().id)
        assertEquals(ruleCopy.id,ruleCopy.actionGroupRepetition.endConditions.conditions.single().eventId)
    }
}
