package com.xm.zidonghua.core.domain.timing

import android.content.ComponentName
import android.graphics.Point
import android.graphics.Rect
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.EXACT
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=android.app.Application::class)
class ConfigurationTimingAnalyzerTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private fun click(n:Long,owner:Long=100)=Click(id(n),id(owner),"click",0,40,Click.PositionType.USER_SELECTED,Point(10,10))
    private fun pause(n:Long=50,owner:Long=100,ms:Long=500)=Pause(id(n),id(owner),"pause",0,ms)
    private fun rule(n:Long,vararg actions:Action)=RuleEvent(id(n),id(900),"rule $n",AND,actions.map{it.copyBase(eventId=id(n))},priority=n.toInt())
    private fun scene(rules:List<RuleEvent>,sid:Long=900,counters:List<Counter> = emptyList()) = TimingScene(
        Scenario(id(sid),"scene $sid",600),rules.map { it.copy(scenarioId=id(sid)) },counters)
    private fun analyze(vararg rules:RuleEvent)=analyze(scene(rules.toList()))
    private fun analyze(root:TimingScene,vararg children:TimingScene)=ConfigurationTimingAnalyzer().analyze(
        ConfigurationTimingSnapshot(root.scenario.id,(listOf(root)+children).associateBy{it.scenario.id}))
    private fun screen(owner:Long=100)=ScreenCondition.Image(id(70),id(owner),"screen",0,true,0,"fixture",Rect(0,0,20,20),EXACT)
    private fun counter(owner:Long=100)=TriggerCondition.OnCounterCountReached(id(71),id(owner),"counter","n",ComparisonOperation.GREATER_OR_EQUALS,CounterOperationValue.Number(0.0))
    private fun timer(owner:Long=100)=TriggerCondition.OnTimerReached(id(72),id(owner),"timer",1000,false)
    private fun missing(report:ConfigurationTimingReport)=report.findings.filter{it.reason==TimingReason.MISSING_WAIT}
    private fun wait(set:ConditionSet,timeout:WaitTimeoutBehavior=WaitTimeoutBehavior.STOP)=WaitCondition(id(51),id(100),"wait",conditionSet=set,onTimeout=timeout)

    @Test fun `one report includes both internal and cross rule edges`() {
        val result=analyze(rule(100,click(1),click(2)),rule(101,click(3)))
        assertEquals(setOf(id(2),id(3)),missing(result).map{it.target.actionId}.toSet())
        assertTrue(result.complete)
        assertTrue(missing(result).none{it.sources.any{s->s.actionId==it.target.actionId}})
    }
    @Test fun `runtime enabled rules remain reachable and completed one shot rules do not repeat`() {
        val enable=ToggleEvent(id(3),id(100),"enable",0,true,ToggleEvent.ToggleType.ENABLE)
        val result=analyze(rule(100,click(1),enable),rule(101,click(2)).copy(enabledOnStart=false))
        assertEquals(listOf(id(2)),missing(result).map{it.target.actionId})
        assertTrue(missing(result).none{it.target.actionId==id(1)})
    }
    @Test fun `unreachable disabled targets do not generate suggestions`() {
        assertTrue(missing(analyze(rule(100,click(1)),rule(101,click(2)).copy(enabledOnStart=false))).isEmpty())
    }
    @Test fun `pure internal operations carry pending UI changes across rules`() {
        val notice=Notification(id(9),id(101),"notice",0,"message",3)
        val result=analyze(rule(100,click(1)),rule(101,notice),rule(102,click(2)))
        assertTrue(missing(result).any{it.target.ruleId==id(102)&&it.sources.any{s->s.ruleId==id(100)}})
    }
    @Test fun `fixed waits are described rather than labelled proof of screen readiness`() {
        val result=analyze(rule(100,click(1),pause(),click(2)))
        assertTrue(missing(result).isEmpty())
        assertTrue(result.findings.any{it.reason==TimingReason.FIXED_BUFFER&&it.durationMs==500L})
    }
    @Test fun `already satisfied counter waits cannot erase pending UI dependencies`() {
        val result=analyze(scene(listOf(rule(100,click(1),wait(ConditionSet(listOf(counter()))),click(2))),
            counters=listOf(Counter("n",0.0,id(900)))))
        assertTrue(missing(result).any{it.target.actionId==id(2)})
        assertTrue(result.pending.any{it.reason==TimingReason.CONDITION_MAY_PASS_IMMEDIATELY})
    }
    @Test fun `screen wait STOP protects success and CONTINUE retains an unprotected exit`() {
        val set=ConditionSet(listOf(screen()))
        val stopped=analyze(rule(100,click(1),wait(set),click(2)))
        assertTrue(missing(stopped).isEmpty())
        val continued=analyze(rule(100,click(1),wait(set,WaitTimeoutBehavior.CONTINUE),click(2)))
        assertTrue(missing(continued).any{it.target.actionId==id(2)})
        assertTrue(continued.pending.any{it.reason==TimingReason.WAIT_CAN_TIMEOUT})
    }
    @Test fun `OR timer can bypass screen evidence but an explicit entry relative timer provides a buffer`() {
        val result=analyze(rule(100,click(1),wait(ConditionSet(listOf(screen(),counter()),OR)),click(2)))
        assertFalse(missing(result).isEmpty())
        assertTrue(missing(analyze(rule(100,click(1),wait(ConditionSet(listOf(timer()))),click(2)))).isEmpty())
    }
    @Test fun `admission check reports skipping separately from the following guarded action`() {
        val result=analyze(rule(100,click(1)),rule(101,click(2)).copy(conditions=listOf(screen(101))))
        val check=result.pending.single{it.reason==TimingReason.RULE_CONDITION_MAY_SKIP}
        assertNull(check.target.actionId);assertEquals(TimingInsert.AFTER_SOURCE,check.insert)
        assertTrue(missing(result).none{it.target.actionId==id(2)})
    }
    @Test fun `conditionally skipped waits do not clear the bypass path`() {
        val result=analyze(rule(100,click(1)),rule(101,pause()).copy(conditions=listOf(timer(101))),rule(102,click(2)))
        assertTrue(missing(result).any{it.target.ruleId==id(102)&&it.sources.any{s->s.ruleId==id(100)}})
    }
    @Test fun `both branches are analyzed and a wait in only one branch does not protect their merge`() {
        val group=ConditionalActionGroup(id(80),id(100),"branch",conditionSet=ConditionSet(listOf(timer())),
            thenActions=listOf(pause()),elseActions=emptyList())
        val result=analyze(rule(100,click(1),group,click(2)))
        assertTrue(missing(result).any{it.target.actionId==id(2)})
        val both=analyze(rule(100,click(1),group.copy(elseActions=listOf(pause(52))),click(2)))
        assertTrue(missing(both).isEmpty())
    }
    @Test fun `counter changes prune a known unreachable branch`() {
        val change=ChangeCounter(id(40),id(100),"counter",0,"n",ChangeCounter.OperationType.SET,CounterOperationValue.Number(1.0))
        val group=ConditionalActionGroup(id(80),id(100),"branch",conditionSet=ConditionSet(listOf(counter())),
            thenActions=listOf(pause()),elseActions=listOf(click(8),click(9)))
        val result=analyze(scene(listOf(rule(100,click(1),change,group,click(2))),counters=listOf(Counter("n",0.0,id(900)))))
        assertTrue(missing(result).isEmpty())
    }
    @Test fun `infinite gestures stop their path but a returning branch remains reachable`() {
        val forever=click(1).copy(isRepeatInfinite=true)
        assertTrue(missing(analyze(rule(100,forever,click(2),click(3)))).isEmpty())
        val group=ConditionalActionGroup(id(80),id(100),"branch",conditionSet=ConditionSet(listOf(timer())),thenActions=listOf(forever))
        assertTrue(missing(analyze(rule(100,group,click(2),click(3)))).any{it.target.actionId==id(3)})
    }
    @Test fun `double and triple clicks and simultaneous touch strokes stay atomic`() {
        for(n in listOf(2,3)) assertTrue(missing(analyze(rule(100,click(1).copy(repeatCount=n)))).isEmpty())
        val gesture=TouchGesture(listOf(TouchStroke(0,listOf(TouchPoint(0,10f,10f),TouchPoint(300,20f,20f))),
            TouchStroke(1,listOf(TouchPoint(0,40f,40f),TouchPoint(300,30f,30f)))))
        val touch=Touch(id(8),id(100),"pinch",gesture=gesture)
        assertTrue(missing(analyze(rule(100,touch))).isEmpty())
        assertTrue(missing(analyze(rule(100,touch,click(2)))).any{it.target.actionId==id(2)})
    }
    @Test fun `finite group loops check their last to first edge`() {
        val result=analyze(rule(100,click(1),pause(),click(2)).copy(actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.COUNT,3)))
        assertTrue(missing(result).any{it.target.actionId==id(1)&&it.sources.any{s->s.actionId==id(2)}})
    }
    @Test fun `UNTIL can execute zero times without fabricating a wait`() {
        val loop=rule(101,pause()).copy(actionGroupRepetition=ActionGroupRepetition(ActionGroupRepeatMode.UNTIL,
            endConditions=ConditionSet(listOf(counter(101)))))
        val result=analyze(scene(listOf(rule(100,click(1)),loop,rule(102,click(2))),counters=listOf(Counter("n",0.0,id(900)))))
        assertTrue(missing(result).any{it.target.ruleId==id(102)})
    }
    @Test fun `recurring round edges converge and a rule own cooldown does not protect unrelated inputs`() {
        val recurring=rule(100,click(1)).copy(isRepeatInfinite=true)
        assertTrue(missing(analyze(recurring)).any{it.target.actionId==id(1)})
        assertTrue(missing(analyze(recurring.copy(cooldownMs=500))).isEmpty())
        val result=analyze(recurring.copy(cooldownMs=500),rule(101,click(2)).copy(isRepeatInfinite=true))
        assertTrue(missing(result).any{it.target.actionId==id(1)&&it.sources.any{s->s.actionId==id(2)}})
    }
    @Test fun `called scene inputs and returns are analyzed in the caller context`() {
        val call=RunScene(id(4),id(100),"call",0,id(901),"child")
        val child=scene(listOf(rule(200,click(5),click(6))),901)
        val result=analyze(scene(listOf(rule(100,click(1),call,click(2)))),child)
        assertTrue(missing(result).any{it.target.sceneId==id(901)&&it.target.actionId==id(5)})
        assertTrue(missing(result).any{it.target.sceneId==id(901)&&it.target.actionId==id(6)})
        assertTrue(missing(result).any{it.target.sceneId==id(900)&&it.target.actionId==id(2)&&it.sources.any{s->s.sceneId==id(901)}})
    }
    @Test fun `a nonreturning child does not invent following caller inputs`() {
        val call=RunScene(id(4),id(100),"call",0,id(901),"child")
        val child=scene(listOf(rule(200,click(5).copy(isRepeatInfinite=true))),901)
        assertTrue(missing(analyze(scene(listOf(rule(100,call,click(2),click(3)))),child)).isEmpty())
    }
    @Test fun `missing and recursive references never receive an all clear report`() {
        val call=RunScene(id(4),id(100),"call",0,id(901),"child")
        assertTrue(analyze(rule(100,call)).pending.any{it.reason==TimingReason.INVALID_REFERENCE})
        assertTrue(analyze(rule(100,call.copy(targetScenarioId=id(900)))).pending.any{it.reason==TimingReason.RECURSIVE_CALL})
    }
    @Test fun `buffer and screen checks do not refresh the original detected coordinates`() {
        val detected=click(2).copy(positionType=Click.PositionType.ON_DETECTED_CONDITION,clickOnConditionId=id(70))
        val result=analyze(rule(100,click(1),pause(),detected).copy(conditions=listOf(screen())))
        assertTrue(result.pending.any{it.reason==TimingReason.STALE_POSITION})
        assertTrue(missing(result).isEmpty())
    }
    @Test fun `executor built in activity and navigation barriers avoid duplicate fixed wait suggestions`() {
        val launch=Intent(id(8),id(100),"launch",0,false,false,"android.intent.action.MAIN",ComponentName("test","Activity"),0)
        assertTrue(missing(analyze(rule(100,launch,click(1)))).isEmpty())
        val back=SystemAction(id(9),id(100),"back",0,SystemAction.Type.BACK)
        assertTrue(missing(analyze(rule(100,back),rule(101,click(1)))).isEmpty())
    }
    @Test fun `budgets and cancellation are explicit rather than silently losing uncovered paths`() {
        val root=scene(listOf(rule(100,click(1),click(2))))
        val snap=ConfigurationTimingSnapshot(id(900),mapOf(id(900) to root))
        val limited=ConfigurationTimingAnalyzer(maxNodes=1).analyze(snap)
        assertFalse(limited.complete);assertTrue(limited.pending.any{it.reason==TimingReason.ANALYSIS_LIMIT})
        try { ConfigurationTimingAnalyzer().analyze(snap){true};fail("Cancellation ignored") }
        catch(_:java.util.concurrent.CancellationException) { }
    }
    @Test fun `safe insertion updates the exact branch and leaves its opposite untouched`() {
        val group=ConditionalActionGroup(id(80),id(100),"branch",conditionSet=ConditionSet(listOf(timer())),
            thenActions=listOf(click(1),click(2)),elseActions=listOf(click(3),click(4)))
        val root=scene(listOf(rule(100,group)))
        val issue=missing(analyze(root)).first{it.target.branch?.otherwise==false}
        val changed=root.withTimingGuard(issue.target,pause(),false)!!
        val edited=changed.rules.single().actions.single() as ConditionalActionGroup
        assertTrue(edited.thenActions[1] is Pause);assertEquals(group.elseActions,edited.elseActions)
        assertNull(root.withTimingGuard(issue.target.copy(actionId=id(999)),pause(),false))
    }
    @Test fun `frozen snapshots reject geometry mutation and changing a callee changes the revision`() {
        val original=scene(listOf(rule(100,click(1),click(2))))
        val frozen=original.frozen();val before=ConfigurationTimingSnapshot(id(900),mapOf(id(900) to frozen)).revision
        (original.rules.single().actions.first() as Click).position!!.x=99
        assertEquals(10,(frozen.rules.single().actions.first() as Click).position!!.x)
        assertNotEquals(before,ConfigurationTimingSnapshot(id(900),mapOf(id(900) to original)).revision)
    }
    @Test fun `same frame detection is reported even after an explicit fixed buffer`() {
        val next=rule(101,click(2).copy(positionType=Click.PositionType.ON_DETECTED_CONDITION,clickOnConditionId=id(70)))
            .copy(conditions=listOf(screen(101)))
        val result=analyze(rule(100,click(1),pause()).copy(keepDetecting=true),next)
        assertTrue(result.pending.any{it.reason==TimingReason.STALE_FRAME && it.target.ruleId==id(101)})
        assertTrue(result.pending.any{it.reason==TimingReason.STALE_POSITION && it.target.actionId==id(2)})
        val fresh=analyze(rule(100,click(1),pause()).copy(keepDetecting=false),next)
        assertFalse(fresh.pending.any{it.reason==TimingReason.STALE_FRAME || it.reason==TimingReason.STALE_POSITION})
    }
    @Test fun `mixed OR detected-position configuration is rejected before timing is labelled valid`() {
        val detected=click(2).copy(positionType=Click.PositionType.ON_DETECTED_CONDITION)
        val input=scene(listOf(rule(100,detected).copy(conditionOperator=OR,conditions=listOf(screen(),counter()))),
            counters=listOf(Counter("n",0.0,id(900))))
        assertTrue(analyze(input).pending.any{it.reason==TimingReason.INCOMPLETE_CONFIGURATION})
    }

    @Test fun `disable and reenable clears the earlier rule cooldown guarantee`() {
        val recurring=rule(100,click(1)).copy(isRepeatInfinite=true,cooldownMs=500)
        fun toggle(n:Long,type:ToggleEvent.ToggleType)=ToggleEvent(id(n),id(101),"Toggle",0,
            eventToggles=listOf(com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle(id(n+1000),id(n),id(100),type)))
        val reset=rule(101,toggle(10,ToggleEvent.ToggleType.DISABLE),toggle(11,ToggleEvent.ToggleType.ENABLE)).copy(isRepeatInfinite=true)
        assertTrue(missing(analyze(recurring,reset)).any{it.target.actionId==id(1)})
    }
    @Test fun `reenabling a one shot timer makes its screen action reachable in later rounds`() {
        val recurring=rule(100,click(1)).copy(isRepeatInfinite=true,conditions=listOf(timer()))
        val enable=ToggleEvent(id(10),id(101),"Enable",0,eventToggles=listOf(
            com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle(id(11),id(10),id(100),ToggleEvent.ToggleType.ENABLE)))
        val next=rule(101,click(2,101),enable).copy(isRepeatInfinite=true)
        assertTrue(missing(analyze(recurring,next)).any{it.target.actionId==id(1)&&it.sources.any{s->s.actionId==id(2)}})
    }

    @Test fun `launch Home and Recents do not consume the earlier screen but Back can`() {
        val launch=Intent(id(8),id(100),"Launch",0,false,false,"android.intent.action.MAIN",ComponentName("test","Activity"),0)
        val home=SystemAction(id(9),id(100),"Home",0,SystemAction.Type.HOME)
        assertTrue(missing(analyze(rule(100,click(1),launch,click(2)))).isEmpty())
        assertTrue(missing(analyze(rule(100,click(1),home,click(2)))).isEmpty())
        assertTrue(missing(analyze(rule(100,click(1),home.copy(type=SystemAction.Type.RECENT_APPS),click(2)))).isEmpty())
        assertTrue(missing(analyze(rule(100,click(1),home.copy(type=SystemAction.Type.BACK)))).isNotEmpty())
    }

}
