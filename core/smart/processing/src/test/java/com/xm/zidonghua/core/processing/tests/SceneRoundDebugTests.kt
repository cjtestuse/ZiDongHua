package com.xm.zidonghua.core.processing.tests

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.domain.*
import io.mockk.mockk
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class SceneRoundDebugTests {
    @Test fun `three rounds require confirmation at every boundary and retain completed-step editing`()=runTest {
        val id=Identifier(databaseId=1)
        val action=ChangeCounter(Identifier(databaseId=2),id,"Add",0,"n",ChangeCounter.OperationType.ADD,CounterOperationValue.Number(1.0))
        val rule=RuleEvent(id,id,"Rule",AND,listOf(action))
        val p=ScenarioProcessor(null,mockk(relaxed=true),false,listOf(rule),listOf(Counter("n",0.0,id)),{_,_,_->null},
            mockk(relaxed=true),onStopRequested={},progressListener=null,executionCount=3)
        p.onScenarioStart(ApplicationProvider.getApplicationContext())
        val s=RuleDebugSession(listOf(rule));s.configureSceneRounds(3,false)
        backgroundScope.launch {
            s.run({p.checkDebugConditions(s.state.value.event,null,true)},p::executeDebugAction,p::ruleSkipReason,p::completeDebugRule,p::endDebugRound,
                onSceneRoundCompleted={p.completeSceneRoundIfFinished();p.canStartNextSceneRound},startNextSceneRound={assertTrue(p.startNextSceneRound())})
        }
        fun step(){assertTrue(s.next());runCurrent()}
        try {
            runCurrent()
            for(round in 1..3) {
                assertEquals(round.toLong(),s.state.value.sceneRound)
                assertEquals((round-1).toDouble(),p.processingState.getCounterValue("n")!!,0.0)
                step();step();assertEquals(RuleDebugPhase.NEXT_RULE,s.state.value.phase);step()
                assertEquals(round.toDouble(),p.processingState.getCounterValue("n")!!,0.0)
                assertTrue(s.state.value.canEdit)
                if(round<3) {assertTrue(s.state.value.pendingSceneRound);assertEquals(RuleDebugPhase.ROUND_COMPLETED,s.state.value.phase);step()}
            }
            assertEquals(RuleDebugPhase.COMPLETED,s.state.value.phase);assertTrue(s.state.value.canEdit)
            assertFalse(s.next());assertEquals(3L,p.completedSceneRounds)
        }finally{s.stop();p.onScenarioEnd()}
    }
}
