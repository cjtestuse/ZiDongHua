package com.xm.zidonghua.feature.smart.config.domain.usecase.counter

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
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
class ReplaceCounterUseCaseTest {
    private val scene=Scenario(Identifier(databaseId=1),"Scene",720)
    private val eid=Identifier(databaseId=2)
    private fun id(n:Long)=Identifier(databaseId=n)
    private val from=Counter("old",0.0,scene.id)
    private val to=Counter("new",0.0,scene.id)
    private val condition=TriggerCondition.OnCounterCountReached(id(3),eid,"Counter","old",ComparisonOperation.EQUALS,CounterOperationValue.Counter("old"))
    private fun rule(actions:List<Action>,conditions:List<Condition> = emptyList())=RuleEvent(eid,scene.id,"Rule",AND,actions,conditions)
    private suspend fun renamed(rule:RuleEvent):RuleEvent {
        val repository=mockk<IRepository>(relaxed=true) {
            coEvery {getScenario(1)} returns scene
            coEvery {getRules(1)} returns listOf(rule)
            coEvery {getCounters(1)} returns listOf(from,to)
        }
        val edition=EditionRepository(repository,mockk(relaxed=true))
        assertTrue(edition.startEdition(1))
        ReplaceCounterUseCase(edition)(from,to)
        return edition.editionState.getAllEditedEvents().single() as RuleEvent
    }
    @Test fun `root condition name and operand are both renamed in final editor draft`()=runTest {
        val result=renamed(rule(listOf(Pause(id(4),eid,"Pause",0,1)),listOf(condition)))
        val updated=result.conditions.single() as TriggerCondition.OnCounterCountReached
        assertEquals("new",updated.counterName);assertEquals(CounterOperationValue.Counter("new"),updated.counterValue)
    }
    @Test fun `counter action target and operand are both renamed`()=runTest {
        val action=ChangeCounter(id(4),eid,"Change",0,"old",ChangeCounter.OperationType.ADD,CounterOperationValue.Counter("old"))
        val updated=renamed(rule(listOf(action))).actions.single() as ChangeCounter
        assertEquals("new",updated.counterName);assertEquals(CounterOperationValue.Counter("new"),updated.operationValue)
    }
    @Test fun `text and notification replace full counter tokens without corrupting similar names`()=runTest {
        val actions=listOf(SetText(id(4),eid,"Text",0,"{old}/{older}",false),Notification(id(5),eid,"Notify",1,messageText="{old}",channelImportance=3))
        val result=renamed(rule(actions)).actions
        assertEquals("{new}/{older}",(result[0] as SetText).text);assertEquals("{new}",(result[1] as Notification).messageText)
    }
    @Test fun `wait branch bodies and group end condition are renamed together`()=runTest {
        val wait=WaitCondition(id(4),eid,"Wait",conditionSet=ConditionSet(listOf(condition)))
        val branch=ConditionalActionGroup(id(5),eid,"Branch",conditionSet=ConditionSet(listOf(condition)),
            thenActions=listOf(wait),elseActions=listOf(SetText(id(6),eid,"Text",0,"{old}",false)))
        val result=renamed(rule(listOf(branch)).copy(actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.UNTIL,endConditions=ConditionSet(listOf(condition)))))
        val updated=result.actions.single() as ConditionalActionGroup
        assertEquals("new",(updated.conditionSet.conditions.single() as TriggerCondition.OnCounterCountReached).counterName)
        assertEquals("new",((updated.thenActions.single() as WaitCondition).conditionSet.conditions.single() as TriggerCondition.OnCounterCountReached).counterName)
        assertEquals("{new}",(updated.elseActions.single() as SetText).text)
        assertEquals("new",(result.actionGroupRepetition.endConditions.conditions.single() as TriggerCondition.OnCounterCountReached).counterName)
    }
    @Test fun `unrelated settings conditions and actions are preserved`()=runTest {
        val original=rule(listOf(Pause(id(4),eid,"Pause",0,17)),listOf(TriggerCondition.OnTimerReached(id(8),eid,"Timer",500,true)))
            .copy(cooldownMs=600,repeatCount=4)
        assertEquals(original,renamed(original))
    }
}
