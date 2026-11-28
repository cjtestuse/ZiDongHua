package com.xm.zidonghua.core.domain.timing

import android.graphics.Point
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=android.app.Application::class)
class TimingSnapshotTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private fun scene(n:Long, vararg targets:Long)=TimingScene(Scenario(id(n),"scene",720),listOf(RuleEvent(id(n+100),id(n),"rule",AND,
        targets.mapIndexed { index,target -> RunScene(id(n*100+index),id(n+100),"call",priority=index,targetScenarioId=id(target)) })))
    @Test fun `reachable calls load once and unsaved overrides win`()=runTest {
        val repo=mockk<IRepository>(relaxed=true)
        val root=scene(1,2,2);val child=scene(2,1)
        coEvery{repo.getScenario(2)} returns child.scenario;coEvery{repo.getRules(2)} returns child.rules;coEvery{repo.getCounters(2)} returns emptyList()
        val snapshot=TimingSnapshotLoader(repo).load(root)
        assertEquals(setOf(id(1),id(2)),snapshot.scenes.keys)
        coVerify(exactly=1){repo.getScenario(2)}
        val override=child.copy(scenario=child.scenario.copy(name="unsaved"))
        assertEquals("unsaved",TimingSnapshotLoader(repo).load(root,mapOf(id(2) to override)).scenes[id(2)]!!.scenario.name)
    }
    @Test fun `revision is stable for equivalent snapshots and changes on deep edits`() {
        val click=Click(id(1),id(101),"Click",0,40,Click.PositionType.USER_SELECTED,Point(2,3))
        val original=scene(1).let{it.copy(rules=listOf(it.rules.single().copy(actions=listOf(click))))}
        val first=ConfigurationTimingSnapshot(id(1),mapOf(id(1) to original.frozen()))
        val second=ConfigurationTimingSnapshot(id(1),mapOf(id(1) to original.frozen()))
        assertEquals(first.revision,second.revision)
        click.position!!.x=99
        val changed=ConfigurationTimingSnapshot(id(1),mapOf(id(1) to original.frozen()))
        assertNotEquals(first.revision,changed.revision)
    }
    @Test fun `cached summaries invalidate every dependent root without retaining configuration`() {
        TimingAnalysisCache.clear()
        val root=scene(1,2);val child=scene(2)
        val snapshot=ConfigurationTimingSnapshot(id(1),mapOf(id(1) to root,id(2) to child))
        TimingAnalysisCache.put(snapshot,ConfigurationTimingReport(snapshot.revision,emptyList(),true,10))
        assertNotNull(TimingAnalysisCache.get(id(1)));TimingAnalysisCache.invalidate(id(2));assertNull(TimingAnalysisCache.get(id(1)))
    }
    @Test fun `large configurations are bounded and never modify their input`() {
        val rule=RuleEvent(id(101),id(1),"long",AND,(1L..1500).map { Click(id(it+1000),id(101),"Click",it.toInt(),40,Click.PositionType.USER_SELECTED,Point(5,5)) })
        val config=TimingScene(Scenario(id(1),"Long",720),listOf(rule))
        val snapshot=ConfigurationTimingSnapshot(id(1),mapOf(id(1) to config));val before=snapshot.revision
        val started=System.nanoTime();val result=ConfigurationTimingAnalyzer().analyze(snapshot)
        val elapsed=(System.nanoTime()-started)/1_000_000
        assertEquals(1499,result.pending.size);assertTrue(result.complete)
        assertEquals(before,snapshot.revision);assertEquals(1500,config.rules.single().actions.size)
        // Broad runaway bound, not a device benchmark; exact measurements are saved in the QA report.
        assertTrue("analysis runaway: $elapsed ms",elapsed<10_000)
        println("TIMING_PERFORMANCE actions=1500 nodes=${result.visitedNodes} durationMs=$elapsed")
    }
}
