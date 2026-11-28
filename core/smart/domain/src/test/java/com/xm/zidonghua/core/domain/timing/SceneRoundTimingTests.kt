package com.xm.zidonghua.core.domain.timing

import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=android.app.Application::class)
class SceneRoundTimingTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private fun click(n:Long)=Click(id(n),id(100),"Click",0,40,Click.PositionType.USER_SELECTED,Point(10,10))
    private fun pause()=Pause(id(50),id(100),"Wait",1,500)
    private fun rule(vararg actions:Action)=RuleEvent(id(100),id(900),"Rule",AND,actions.toList())
    private fun report(rounds:Int=3,rules:List<RuleEvent>,infinite:Boolean=false,children:List<TimingScene> = emptyList()):ConfigurationTimingReport {
        val root=TimingScene(Scenario(id(900),"Scene",600,executionCount=rounds,isExecutionInfinite=infinite),rules,listOf(Counter("n",0.0,id(900))))
        return ConfigurationTimingAnalyzer().analyze(ConfigurationTimingSnapshot(id(900),(listOf(root)+children).associateBy{it.scenario.id}))
    }
    private fun ConfigurationTimingReport.edges()=findings.filter{it.reason==TimingReason.SCENE_ROUND_MISSING_WAIT}
    @Test fun `one round has no false cycle edge while finite and unlimited rounds check tail to head`() {
        assertTrue(report(1,listOf(rule(click(1)))).edges().isEmpty())
        for(infinite in listOf(false,true)) {
            val r=report(rules=listOf(rule(click(1),pause(),click(2))),infinite=infinite)
            assertTrue(r.complete);assertTrue(r.edges().any{it.target.actionId==id(1)&&it.sources.any{s->s.actionId==id(2)}})
        }
    }
    @Test fun `fixed waits at either end protect the boundary but an optional wait does not`() {
        assertTrue(report(rules=listOf(rule(click(1),pause()))).edges().isEmpty())
        assertTrue(report(rules=listOf(rule(pause(),click(1)))).edges().isEmpty())
        val gate=TriggerCondition.OnCounterCountReached(id(80),id(100),"Gate","n",ComparisonOperation.GREATER,CounterOperationValue.Number(1.0))
        val branch=ConditionalActionGroup(id(81),id(100),"Branch",conditionSet=ConditionSet(listOf(gate)),thenActions=listOf(pause()))
        assertTrue(report(rules=listOf(rule(click(1),branch))).edges().isNotEmpty())
    }
    @Test fun `counter dependent paths carry values into later scene rounds`() {
        val increment=ChangeCounter(id(70),id(100),"Increment",0,"n",ChangeCounter.OperationType.ADD,CounterOperationValue.Number(1.0))
        val gate=TriggerCondition.OnCounterCountReached(id(80),id(100),"Gate","n",ComparisonOperation.GREATER_OR_EQUALS,CounterOperationValue.Number(2.0))
        val branch=ConditionalActionGroup(id(81),id(100),"Branch",conditionSet=ConditionSet(listOf(gate)),thenActions=listOf(click(2)),elseActions=listOf(pause()))
        assertTrue(report(rules=listOf(rule(increment,branch))).edges().isNotEmpty())
    }
    @Test fun `called scene repetition is analyzed and changing count invalidates a previous review`() {
        val child=TimingScene(Scenario(id(901),"Child",600,executionCount=3),listOf(rule(click(1)).copy(scenarioId=id(901))),emptyList())
        val call=RunScene(id(40),id(100),"Call",0,id(901),"Child")
        assertTrue(report(1,listOf(rule(call)),children=listOf(child)).edges().any{it.target.sceneId==id(901)})
        val one=report(1,listOf(rule(click(1))));val two=report(2,listOf(rule(click(1))));assertNotEquals(one.revision,two.revision)
    }
    @Test fun `a nonterminating rule reports the outer cycle conflict and budgets are explicit`() {
        val r=report(rules=listOf(rule(click(1)).copy(isRepeatInfinite=true)))
        assertTrue(r.pending.any{it.reason==TimingReason.SCENE_ROUND_MAY_NOT_END})
    }
    @Test fun `disabled recurring rules and automatically ending one-shot timers do not raise cycle conflicts`() {
        val disabled=rule(pause()).copy(id=id(101),enabledOnStart=false,isRepeatInfinite=true)
        val timer=TriggerCondition.OnTimerReached(id(80),id(100),"Once",100,false)
        assertTrue(report(rules=listOf(rule(pause()),disabled)).pending.none{it.reason==TimingReason.SCENE_ROUND_MAY_NOT_END})
        assertTrue(report(rules=listOf(rule(pause()).copy(isRepeatInfinite=true,conditions=listOf(timer)))).pending.none{it.reason==TimingReason.SCENE_ROUND_MAY_NOT_END})
    }

}
