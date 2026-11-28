package com.xm.zidonghua.feature.smart.config.ui.copy.event

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.GetRulesForCopyUseCase
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class UnifiedRuleCopyTests {
    private val scene = Scenario(Identifier(databaseId = 1), "Copy", 600)
    private val rule = RuleEvent(Identifier(databaseId = 10), scene.id, "Timer rule", AND,
        actions = listOf(Pause(Identifier(databaseId = 11), Identifier(databaseId = 10), "Wait", 0, 100)),
        conditions = listOf(TriggerCondition.OnTimerReached(Identifier(databaseId = 12), Identifier(databaseId = 10), "Timer", 200, true)),
        cooldownMs = 250, repeatCount = 3)
    private val other = rule.copy(id = Identifier(databaseId = 20), scenarioId = Identifier(databaseId = 2), name = "Other")
    private val repository = mockk<IRepository>(relaxed = true)
    private lateinit var edition: EditionRepository
    private lateinit var model: EventCopyViewModel

    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        coEvery { repository.getScenario(1) } returns scene
        coEvery { repository.getRules(1) } returns listOf(rule)
        coEvery { repository.getCounters(1) } returns emptyList()
        every { repository.allRules } returns flowOf(listOf(rule, other))
        edition = EditionRepository(repository, mockk(relaxed = true))
    }

    @After fun cleanup() {
        if (::model.isInitialized) runTest { model.viewModelScope.coroutineContext[Job]?.cancelAndJoin() }
        Dispatchers.resetMain()
    }

    private suspend fun TestScope.openCopy() {
        assertTrue(edition.startEdition(1))
        model = EventCopyViewModel(GetRulesForCopyUseCase(StandardTestDispatcher(testScheduler), edition, repository),
            mockk(relaxed = true), edition)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect() }
        runCurrent()
    }

    @Test fun `current and other scenario rules load without selecting an obsolete list type`() = runTest {
        openCopy()
        assertEquals(listOf("Timer rule", "Other"), model.uiState.value!!.items.filterIsInstance<EventCopyItem.EventItem>().map { it.name })
        model.updateSearchQuery("Other")
        runCurrent()
        assertEquals(listOf("Other"), model.uiState.value!!.items.filterIsInstance<EventCopyItem.EventItem>().map { it.name })
    }

    @Test fun `copy retains timer action repeat and interval with new linked identifiers`() = runTest {
        openCopy()
        model.toggleCheckedForCopy(rule)
        runCurrent()
        val copy = model.getEventsCopy().single() as RuleEvent
        assertNotEquals(rule.id, copy.id)
        assertEquals(scene.id, copy.scenarioId)
        assertEquals(3, copy.repeatCount)
        assertEquals(250L, copy.cooldownMs)
        assertEquals(100L, (copy.actions.single() as Pause).pauseDuration)
        assertEquals(200L, (copy.conditions.single() as TriggerCondition.OnTimerReached).durationMs)
        assertEquals(copy.id, copy.actions.single().eventId)
        assertEquals(copy.id, copy.conditions.single().eventId)
        model.saveCopyEvents(listOf(copy))
        assertEquals(2, edition.editionState.editedRulesState.first().value!!.size)
    }

    @Test fun `empty search is distinct from browsing and clearing a query never restores all rules`() = runTest {
        openCopy()
        val all = model.uiState.value!!
        for (query in listOf("", "   ")) {
            model.updateSearchQuery(query); runCurrent()
            assertTrue(model.uiState.value!!.items.isEmpty())
        }
        model.updateSearchQuery("  tImEr  "); runCurrent()
        assertEquals(listOf(rule.name), model.uiState.value!!.items.filterIsInstance<EventCopyItem.EventItem>().map { it.name })
        model.updateSearchQuery("missing"); runCurrent()
        assertTrue(model.uiState.value!!.items.isEmpty())
        model.updateSearchQuery(""); runCurrent()
        assertTrue(model.uiState.value!!.items.isEmpty())
        model.updateSearchQuery(null); runCurrent()
        assertEquals(all, model.uiState.value)
    }

    @Test fun `each input is acknowledged even when several queries produce identical rule results`() = runTest {
        openCopy()
        for (query in listOf("tim", "time", "timer")) {
            model.updateSearchQuery(query); runCurrent()
            assertEquals(query, model.uiState.value!!.searchQuery)
            assertEquals(listOf(rule.name), model.uiState.value!!.items.filterIsInstance<EventCopyItem.EventItem>().map { it.name })
        }
        model.updateSearchQuery(""); runCurrent()
        assertEquals("", model.uiState.value!!.searchQuery)
        model.updateSearchQuery("missing"); runCurrent()
        assertEquals("missing", model.uiState.value!!.searchQuery)
        assertTrue(model.uiState.value!!.items.isEmpty())
    }
}
