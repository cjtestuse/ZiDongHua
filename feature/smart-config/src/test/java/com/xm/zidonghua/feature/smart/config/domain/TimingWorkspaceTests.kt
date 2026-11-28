package com.xm.zidonghua.feature.smart.config.domain

import android.graphics.Point
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.timing.*
import com.xm.zidonghua.feature.smart.config.data.ScenarioEditor
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=android.app.Application::class)
class TimingWorkspaceTests {
    private fun id(n:Long) = Identifier(databaseId=n)
    private fun click(n:Long, r:Long=100)=Click(id(n),id(r),"Click",0,40,Click.PositionType.USER_SELECTED,Point(10,10))
    private fun root(vararg actions:Action)=TimingScene(Scenario(id(900),"Root",720), listOf(RuleEvent(id(100),id(900),"Rule",AND,actions.toList())))
    private fun pause(owner:Long=100)=Pause(id(5000),id(owner),"Wait",0,350)
    private class Fixture(val workspace:TimingWorkspace, val read:()->TimingScene, val write:(TimingScene)->Unit)
    private fun TestScope.fixture(initial:TimingScene, repository:IRepository=mockk(relaxed=true)):Fixture {
        var draft=initial;var seq=10000L
        val dispatcher=StandardTestDispatcher(testScheduler)
        val workspace=TimingWorkspace(repository,{draft},{draft=it},{Identifier(id=++seq,asTemporary=true)},dispatcher,dispatcher,dispatcher)
        return Fixture(workspace,{draft},{draft=it})
    }
    @Test fun `complete result replaces local checks and one edit is reversible without saving`()=runTest {
        val repo=mockk<IRepository>(relaxed=true)
        val f=fixture(root(click(1),click(2)),repo)
        val result=f.workspace.fresh()!!;val finding=result.pending.single()
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.apply(result.report.revision,finding.key,pause()))
        assertTrue(f.read().rules.single().actions[1] is Pause)
        assertTrue(f.workspace.fresh()!!.pending.isEmpty())
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.undoLast())
        assertEquals(listOf(id(1),id(2)),f.read().rules.single().actions.map{it.id})
        coVerify(exactly=0){repo.updateScenario(any(),any(),any())}
    }
    @Test fun `stale suggestions cannot write after reorder edit or delete`()=runTest {
        val f=fixture(root(click(1),click(2)))
        val report=f.workspace.fresh()!!;val finding=report.pending.single()
        f.write(root(click(2),click(1)))
        assertEquals(TimingWorkspace.EditResult.STALE,f.workspace.apply(report.report.revision,finding.key,pause()))
        assertEquals(listOf(id(2),id(1)),f.read().rules.single().actions.map{it.id})
    }
    @Test fun `undo refuses to overwrite subsequent user changes`()=runTest {
        val f=fixture(root(click(1),click(2)));val result=f.workspace.fresh()!!
        f.workspace.apply(result.report.revision,result.pending.single().key,pause())
        val changed=f.read().copy(scenario=f.read().scenario.copy(name="My edit"));f.write(changed)
        assertEquals(TimingWorkspace.EditResult.STALE,f.workspace.undoLast());assertEquals(changed,f.read())
    }
    @Test fun `continuous decisions are shared and relevant content changes invalidate them`()=runTest {
        val f=fixture(root(click(1),click(2)));val result=f.workspace.fresh()!!
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.keepContinuous(result.report.revision,result.pending.single().key))
        assertTrue(f.workspace.fresh()!!.pending.isEmpty())
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.reviewAgain(result.report.revision,result.pending.single().key))
        assertEquals(1,f.workspace.fresh()!!.pending.size)
        f.workspace.keepContinuous(result.report.revision,result.pending.single().key)
        f.write(root(click(1).copy(position=Point(20,20)),click(2)))
        assertEquals(1,f.workspace.fresh()!!.pending.size)
    }
    @Test fun `child repairs remain draft and use one atomic save with original configuration`()=runTest {
        val repo=mockk<IRepository>(relaxed=true)
        val child=TimingScene(Scenario(id(901),"Child",720),listOf(RuleEvent(id(101),id(901),"Child rule",AND,listOf(click(3,101),click(4,101)))))
        coEvery {repo.getScenario(901)} returns child.scenario;coEvery{repo.getRules(901)} returns child.rules;coEvery{repo.getCounters(901)} returns emptyList()
        coEvery{repo.updateConfigurations(any(),any())} returns true
        val f=fixture(root(RunScene(id(1),id(100),"Call",priority=0,targetScenarioId=id(901),targetScenarioName="Child")),repo)
        val result=f.workspace.fresh()!!;val finding=result.pending.single()
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.apply(result.report.revision,finding.key,pause(101)))
        assertTrue(f.workspace.relatedChanged.value);assertTrue(f.workspace.fresh()!!.pending.isEmpty())
        coVerify(exactly=0){repo.updateConfigurations(any(),any())}
        assertTrue(f.workspace.saveRelated(f.read()))
        coVerify {repo.updateConfigurations(match{it.size==2 && it.last().rules.single().actions[1] is Pause},listOf(child.frozen()))}
        f.workspace.stop();assertFalse(f.workspace.relatedChanged.value)
        assertEquals(1,f.workspace.fresh()!!.pending.size)
    }
    @Test fun `predecessor guard protects rule admission rather than being placed after it`()=runTest {
        val screen=ScreenCondition.Image(id(20),id(101),"Target",80,true,0,"fixture",android.graphics.Rect(0,0,100,100),com.xm.zidonghua.core.domain.model.EXACT)
        val initial=root(click(1)).let{it.copy(rules=it.rules+RuleEvent(id(101),id(900),"Next",AND,listOf(click(2,101)),listOf(screen),priority=1))}
        val f=fixture(initial);val result=f.workspace.fresh()!!;val finding=result.pending.first{it.reason==TimingReason.RULE_CONDITION_MAY_SKIP}
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.apply(result.report.revision,finding.key,pause()))
        assertTrue(f.read().rules.first().actions.last() is Pause)
        assertEquals(listOf(id(2)),f.read().rules.last().actions.map{it.id})
    }
    @Test fun `configuration errors cannot be hidden as continuous`()=runTest {
        val repo=mockk<IRepository>(relaxed=true) { coEvery { getScenario(999) } returns null }
        val f=fixture(root(RunScene(id(1),id(100),"Missing",priority=0,targetScenarioId=id(999),targetScenarioName="Missing")),repo)
        val result=f.workspace.fresh()!!;val finding=result.pending.single()
        assertEquals(TimingWorkspace.EditResult.INVALID,f.workspace.keepContinuous(result.report.revision,finding.key))
    }
    @Test fun `rapid edits coalesce and stopped workspace publishes nothing`()=runTest {
        val f=fixture(root(click(1),click(2)));val edits=MutableStateFlow(0)
        f.workspace.start(edits.map{Unit});runCurrent()
        repeat(40){edits.value=it;f.write(root(click(1),click(2).copy(pressDuration=40L+it)))}
        advanceUntilIdle();assertEquals(f.workspace.fresh()!!.report.revision,f.workspace.result.value!!.report.revision)
        f.workspace.stop();f.workspace.refresh();advanceUntilIdle();assertNull(f.workspace.result.value)
    }
    @Test fun `active branch projects into full scene and a fix updates only that branch draft`() {
        val editor=ScenarioEditor();val scene=root(click(1));val set=ConditionSet(listOf(TriggerCondition.OnTimerReached(id(20),id(100),"Timer",1000,false)))
        val group=ConditionalActionGroup(id(21),id(100),"Branch",conditionSet=set,thenActions=listOf(click(1),click(2)))
        val rule=scene.rules.single().copy(actions=listOf(group))
        editor.startEdition(scene.scenario,listOf(rule),emptyList());editor.startEventEdition(rule)
        editor.currentEventEditor.value!!.actionsEditor.startItemEdition(group)
        editor.pushInlineEditor(rule.copy(actions=group.thenActions),TimingBranch(group.id,false))
        editor.updateActionsOrder(listOf(click(1),click(3)))
        val snapshot=editor.timingConfiguration()!!
        assertEquals(id(3),(snapshot.rules.single().actions.single() as ConditionalActionGroup).thenActions.last().id)
        val place=TimingPlace(id(900),id(100),id(3),TimingBranch(group.id,false))
        editor.replaceTimingConfiguration(snapshot.withTimingGuard(place,pause(),false)!!)
        assertTrue(editor.currentEventEditor.value!!.actionsEditor.editedList.value!![1] is Pause)
        assertEquals(rule,editor.getAllEditedEvents().single())
        val branch=editor.popInlineEditor();assertTrue(branch.actions[1] is Pause)
        assertTrue((editor.currentEventEditor.value!!.actionsEditor.editedItem.value as ConditionalActionGroup).thenActions[1] is Pause)
    }
    @Test fun `temporary guard editing restores active draft and never projects child into root`() {
        val editor=ScenarioEditor();val scene=root(click(1),click(2));val rule=scene.rules.single()
        editor.startEdition(scene.scenario,scene.rules,emptyList());editor.startEventEdition(rule.copy(name="Unsaved"))
        val before=editor.timingConfiguration()!!
        val child=TimingScene(Scenario(id(901),"Child",720),listOf(rule.copy(id=id(101),scenarioId=id(901))))
        assertTrue(editor.beginTimingEdit(child,child.rules.single()))
        assertEquals(before,editor.timingConfiguration());editor.endTimingEdit()
        assertEquals("Unsaved",editor.currentEventEditor.value!!.editedItem.value!!.name)
        assertEquals(before,editor.timingConfiguration())
    }
    @Test fun `both conditional predecessor paths receive separate guards in one reversible edit`()=runTest {
        val set=ConditionSet(listOf(TriggerCondition.OnTimerReached(id(40),id(100),"Timer",100,false)))
        val branch=ConditionalActionGroup(id(41),id(100),"Branch",conditionSet=set,
            thenActions=listOf(click(1)),elseActions=listOf(click(2)))
        val screen=ScreenCondition.Image(id(42),id(101),"Target",80,true,0,"fixture",android.graphics.Rect(0,0,50,50),com.xm.zidonghua.core.domain.model.EXACT)
        val initial=root(branch).let { it.copy(rules=it.rules+RuleEvent(id(101),id(900),"Next",AND,listOf(click(3,101)),listOf(screen),priority=1)) }
        val f=fixture(initial);val result=f.workspace.fresh()!!
        val finding=result.pending.first{it.reason==TimingReason.RULE_CONDITION_MAY_SKIP}
        assertEquals(2,finding.sources.size)
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.apply(result.report.revision,finding.key,pause()))
        val edited=f.read().rules.first().actions.single() as ConditionalActionGroup
        assertTrue(edited.thenActions.last() is Pause);assertTrue(edited.elseActions.last() is Pause)
        assertNotEquals(edited.thenActions.last().id,edited.elseActions.last().id)
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.undoLast());assertEquals(initial.frozen(),f.read().frozen())
    }
    @Test fun `edits arriving during a called scene load invalidate the pending insertion`()=runTest {
        val repo=mockk<IRepository>(relaxed=true);val release=CompletableDeferred<Unit>();var block=false
        val child=TimingScene(Scenario(id(901),"Child",720),listOf(RuleEvent(id(101),id(901),"Child",AND,listOf(click(3,101),click(4,101)))))
        coEvery{repo.getScenario(901)} coAnswers { if(block)release.await();child.scenario }
        coEvery{repo.getRules(901)} returns child.rules;coEvery{repo.getCounters(901)} returns emptyList()
        val f=fixture(root(RunScene(id(1),id(100),"Call",0,id(901),"Child")),repo)
        val result=f.workspace.fresh()!!;block=true;TimingAnalysisCache.invalidate(id(901))
        val edit=async {f.workspace.apply(result.report.revision,result.pending.single().key,pause(101))}
        runCurrent();f.write(f.read().copy(scenario=f.read().scenario.copy(name="Changed")));f.workspace.refresh()
        release.complete(Unit);assertEquals(TimingWorkspace.EditResult.STALE,edit.await())
        assertFalse(f.workspace.relatedChanged.value)
    }

    @Test fun `called scene drafts are cached during editing and invalidated by configuration writes`()=runTest {
        val repo=mockk<IRepository>(relaxed=true)
        val child=TimingScene(Scenario(id(901),"Child",720),listOf(RuleEvent(id(101),id(901),"Child",AND,listOf(click(3,101),click(4,101)))))
        coEvery{repo.getScenario(901)} returns child.scenario;coEvery{repo.getRules(901)} returns child.rules;coEvery{repo.getCounters(901)} returns emptyList()
        val f=fixture(root(RunScene(id(1),id(100),"Call",0,id(901),"Child")),repo)
        f.workspace.fresh();f.write(f.read().copy(scenario=f.read().scenario.copy(name="Typing")));f.workspace.fresh()
        coVerify(exactly=1){repo.getScenario(901)}
        TimingAnalysisCache.invalidate(id(901));f.workspace.fresh()
        coVerify(exactly=2){repo.getScenario(901)}
        f.workspace.stop();f.workspace.fresh();coVerify(exactly=3){repo.getScenario(901)}
    }

    @Test fun `changing outer rounds refreshes review and a guarded cycle remains editable and undoable`()=runTest {
        val one=root(click(1));val f=fixture(one)
        assertTrue(f.workspace.fresh()!!.pending.isEmpty())
        f.write(one.copy(scenario=one.scenario.copy(executionCount=3)))
        val result=f.workspace.fresh()!!;val finding=result.pending.single {it.reason==TimingReason.SCENE_ROUND_MISSING_WAIT}
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.apply(result.report.revision,finding.key,pause()))
        assertTrue(f.workspace.fresh()!!.pending.isEmpty())
        assertEquals(TimingWorkspace.EditResult.APPLIED,f.workspace.undoLast())
        assertTrue(f.workspace.fresh()!!.pending.any{it.reason==TimingReason.SCENE_ROUND_MISSING_WAIT})
    }

}
