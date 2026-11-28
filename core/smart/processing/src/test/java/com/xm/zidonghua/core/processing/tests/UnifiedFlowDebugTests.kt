package com.xm.zidonghua.core.processing.tests

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.core.processing.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class UnifiedFlowDebugTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private fun pause(n:Long)=Pause(id(n),id(10),"Pause$n",0,1)
    private val timer=TriggerCondition.OnTimerReached(id(5),id(10),"Timer",300,false)
    private val set=ConditionSet(listOf(timer))
    private fun rule(actions:List<Action>)=RuleEvent(id(10),id(20),"Rule",AND,actions)
    private fun TestScope.step(session:RuleDebugSession) { assertTrue(session.next());runCurrent();assertFalse(session.state.value.busy) }

    @Test fun `branch check never dispatches children and every selected action needs confirmation`()=runTest {
        val a=pause(1);val b=pause(2);val c=pause(3)
        val group=ConditionalActionGroup(id(4),id(10),"Branch",conditionSet=set,thenActions=listOf(a,b),elseActions=listOf(c))
        val session=RuleDebugSession(rule(listOf(group,c)));val calls=mutableListOf<Identifier>();var checks=0
        backgroundScope.launch { session.run({true to emptyList()},{_,action->calls+=action.id},
            evaluateFlowConditions={_,_,_->checks++;true to emptyList()}) };runCurrent()
        step(session);assertEquals(group,session.state.value.currentAction)
        step(session);assertEquals(1,checks);assertTrue(calls.isEmpty());assertEquals(a,session.state.value.currentAction)
        step(session);assertEquals(listOf(a.id),calls);assertEquals(b,session.state.value.currentAction)
        step(session);assertEquals(c,session.state.value.currentAction)
        step(session);assertEquals(listOf(a.id,b.id,c.id),calls)
        assertEquals(RuleDebugPhase.COMPLETED,session.state.value.phase);assertEquals(b.id,session.state.value.history[2].action.id)
    }
    @Test fun `unmet branch uses otherwise or skips empty otherwise without running true actions`()=runTest {
        for (otherwise in listOf(emptyList(),listOf(pause(2)))) {
            val group=ConditionalActionGroup(id(4),id(10),"Branch",conditionSet=set,thenActions=listOf(pause(1)),elseActions=otherwise)
            val session=RuleDebugSession(rule(listOf(group)));val calls=mutableListOf<Identifier>()
            backgroundScope.launch { session.run({true to emptyList()},{_,action->calls+=action.id},evaluateFlowConditions={_,_,_->false to emptyList()}) };runCurrent()
            step(session);step(session)
            if (otherwise.isNotEmpty()) step(session)
            assertEquals(otherwise.map { it.id },calls)
            assertEquals(RuleDebugPhase.COMPLETED,session.state.value.phase)
        }
    }
    @Test fun `each group repetition is visible and consumes one rule trigger after all repetitions`()=runTest {
        val event=rule(listOf(pause(1),pause(2))).copy(actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.COUNT,2))
        val session=RuleDebugSession(listOf(event));var completions=0;val calls=mutableListOf<Identifier>()
        backgroundScope.launch { session.run({true to emptyList()},{_,action->calls+=action.id},onRuleCompleted={completions++}) };runCurrent()
        step(session);step(session);step(session)
        assertEquals(2L,session.state.value.groupIteration);assertEquals(0,completions)
        step(session);step(session)
        assertEquals(listOf(id(1),id(2),id(1),id(2)),calls)
        assertEquals(1,completions);assertEquals(RuleDebugPhase.NEXT_RULE,session.state.value.phase)
    }
    @Test fun `until end condition is checked before entering and between whole groups`()=runTest {
        var actions=0;var checks=0;var completions=0
        val event=rule(listOf(pause(1))).copy(actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.UNTIL,endConditions=set))
        val session=RuleDebugSession(listOf(event))
        backgroundScope.launch { session.run({true to emptyList()},{_,_->actions++},onRuleCompleted={completions++},
            evaluateFlowConditions={_,_,persistent->assertTrue(persistent);checks++;(actions>=2) to emptyList()}) };runCurrent()
        step(session);assertEquals(RuleDebugPhase.GROUP_CONDITION,session.state.value.phase)
        repeat(2) { step(session);assertEquals(RuleDebugPhase.ACTIONS,session.state.value.phase);step(session) }
        assertEquals(0,completions);step(session)
        assertEquals(3,checks);assertEquals(2,actions);assertEquals(1,completions)
    }
    @Test fun `already fulfilled end condition skips every action`()=runTest {
        val event=rule(listOf(pause(1))).copy(actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.UNTIL,endConditions=set))
        val session=RuleDebugSession(event);var actions=0
        backgroundScope.launch { session.run({true to emptyList()},{_,_->actions++},evaluateFlowConditions={_,_,_->true to emptyList()}) };runCurrent()
        step(session);step(session);assertEquals(0,actions);assertEquals(RuleDebugPhase.COMPLETED,session.state.value.phase)
        assertFalse(session.state.value.canStep)
    }
    @Test fun `nested insertion resumes at new child and completed last child stays editable`()=runTest {
        val a=pause(1);val b=pause(2)
        val group=ConditionalActionGroup(id(4),id(10),"Branch",conditionSet=set,thenActions=listOf(a))
        val session=RuleDebugSession(rule(listOf(group)));val calls=mutableListOf<Identifier>()
        backgroundScope.launch { session.run({true to emptyList()},{_,action->calls+=action.id},evaluateFlowConditions={_,_,_->true to emptyList()}) };runCurrent()
        step(session);step(session)
        assertTrue(session.beginEdit());assertTrue(session.finishEdit(listOf(group.copy(thenActions=listOf(b,a))),b.id))
        assertEquals(b,session.state.value.currentAction);assertEquals(0,session.state.value.actionIndex)
        step(session);step(session)
        assertEquals(listOf(b.id,a.id),calls);assertEquals(a,session.state.value.editAction);assertTrue(session.state.value.canEdit)
        val c=pause(3);session.beginEdit();session.finishEdit(listOf(group.copy(thenActions=listOf(b,a,c))),c.id)
        assertEquals(c,session.state.value.currentAction);step(session)
        assertEquals(listOf(b.id,a.id,c.id),calls);assertEquals(RuleDebugPhase.COMPLETED,session.state.value.phase)
    }
    @Test fun `touch repetition is confirmed once for each repeat rather than replaying all at once`()=runTest {
        val touch=Touch(id(1),id(10),"Touch",gesture=TouchGesture(listOf(TouchStroke(0,listOf(TouchPoint(0,10f,20f),TouchPoint(300,10f,20f))))),repeatCount=3)
        val session=RuleDebugSession(rule(listOf(touch)));var calls=0
        backgroundScope.launch { session.run({true to emptyList()},{_,action->assertEquals(1,(action as Touch).repeatCount);calls++}) };runCurrent()
        step(session);repeat(3) {step(session);assertEquals(it+1,calls)}
        assertEquals(RuleDebugPhase.COMPLETED,session.state.value.phase)
    }
}
