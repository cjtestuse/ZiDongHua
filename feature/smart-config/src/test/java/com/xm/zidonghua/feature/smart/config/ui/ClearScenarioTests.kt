package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import io.mockk.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ClearScenarioTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private val repository = mockk<IRepository>(relaxed = true)
    private val edition = EditionRepository(repository, mockk(relaxed = true))
    private val scenario = Scenario(id(1), "Keep", 600, randomize = true, computeRate = 5.0)
    private val counter = Counter("Count", 3.0, id(1))
    private val rule = RuleEvent(id(2), id(1), "Rule", AND, listOf(Pause(id(3), id(2), "Wait", 0, 100)))
    private suspend fun open() {
        coEvery { repository.getScenario(1) } returns scenario
        coEvery { repository.getRules(1) } returns listOf(rule)
        coEvery { repository.getCounters(1) } returns listOf(counter)
        assertTrue(edition.startEdition(1))
    }
    @Test fun `clearing rules keeps scene settings and counters and allows saving an empty scene`() = runTest {
        open(); edition.clearScenarioRules()
        assertEquals(scenario, edition.editionState.getScenario())
        assertEquals(listOf(counter), edition.editionState.getAllEditedCounters())
        assertTrue(edition.editionState.getAllEditedEvents().isEmpty())
        assertTrue(edition.editionState.scenarioCompleteState.first().canBeSaved)
        coVerify(exactly = 0) { repository.updateScenario(any(), any(), any()) }
        coEvery { repository.updateScenario(scenario, emptyList(), listOf(counter)) } returns true
        assertTrue(edition.saveEditions())
        coVerify(exactly = 1) { repository.updateScenario(scenario, emptyList(), listOf(counter)) }
    }
    @Test fun `discarding a cleared scene preserves the stored rules`() = runTest {
        open(); edition.clearScenarioRules(); edition.stopEdition(); open()
        assertEquals(listOf(rule), edition.editionState.getAllEditedEvents())
        coVerify(exactly = 0) { repository.updateScenario(any(), any(), any()) }
    }
    @Test fun `clearing actions keeps the rule and scene draft and does not persist before saving`() = runTest {
        open()
        edition.startEventEdition(rule)
        edition.startActionEdition(rule.actions.single())
        edition.clearEventActions()
        assertEquals(rule.copy(actions = emptyList()), edition.editionState.getEditedEvent())
        assertTrue(edition.editionState.getEditedEventActions<Pause>()!!.isEmpty())
        assertEquals(scenario, edition.editionState.getScenario())
        assertEquals(listOf(counter), edition.editionState.getAllEditedCounters())
        assertEquals(listOf(rule), edition.editionState.getAllEditedEvents())
        coVerify(exactly = 0) { repository.updateScenario(any(), any(), any()) }
        edition.stopEventEdition()
        edition.startEventEdition(rule)
        assertEquals(rule, edition.editionState.getEditedEvent())
    }

    @Test fun `clearing an inline action list leaves the outer rule untouched`() = runTest {
        open()
        edition.startEventEdition(rule)
        val inlineRule = rule.copy(id = id(4), name = "Inline")
        edition.pushInlineEditor(inlineRule)
        edition.clearEventActions()
        assertEquals(inlineRule.copy(actions = emptyList()), edition.popInlineEditor())
        assertEquals(rule, edition.editionState.getEditedEvent())
        assertEquals(rule.actions, edition.editionState.getEditedEventActions<Pause>())
        coVerify(exactly = 0) { repository.updateScenario(any(), any(), any()) }
    }

}
