package com.xm.zidonghua.feature.smart.config.ui

import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.domain.*
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.debug.RuleDebugViewModel
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class EditorRuleDebugTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private val scenario = Scenario(id(1), "Scene", 600)
    private val original = RuleEvent(id(2), id(1), "Rule", AND, listOf(Pause(id(3), id(2), "Wait", 0, 10)))
    private val other = original.copy(id = id(4), name = "Other", priority = 1)
    private val database = mockk<IRepository>(relaxed = true)
    private val processing = mockk<SmartProcessingRepository>(relaxed = true)
    private suspend fun edition(rules: List<RuleEvent>): EditionRepository {
        coEvery { database.getScenario(1) } returns scenario
        coEvery { database.getRules(1) } returns rules
        coEvery { database.getCounters(1) } returns emptyList()
        return EditionRepository(database, mockk(relaxed = true)).also { assertTrue(it.startEdition(1)) }
    }

    @Test fun `editor entry uses only the current draft and does not save or close the parent edition`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val edition = edition(listOf(original, other))
        edition.startEventEdition(original)
        val draft = original.copy(name = "Unsaved rule", actions = listOf((original.actions.single() as Pause).copy(pauseDuration = 75)))
        edition.updateActionsOrder(draft.actions); edition.updateEditedEvent(draft)
        val model = RuleDebugViewModel(edition, processing, database, draft)
        try {
            assertEquals(RuleDebugMode.SINGLE, model.state.value.mode)
            assertEquals(listOf(draft), model.getDebugRules())
            assertFalse(model.state.value.busy)
            model.start(ApplicationProvider.getApplicationContext())
            verify(exactly = 1) { processing.startRuleDebug(any(), scenario, listOf(draft), emptyList(), model.session) }
            model.selectSequence()
            assertEquals(RuleDebugMode.SINGLE, model.state.value.mode)
            model.stop(); assertTrue(model.finishEdition(true)); model.discardEdition(); runCurrent()
            assertEquals(draft, edition.editionState.getEditedEvent())
            assertEquals(listOf(original, other), edition.editionState.getAllEditedEvents())
            assertTrue(edition.editionState.editedEventState.first().hasChanged)
            assertEquals(scenario, edition.editionState.getScenario())
            coVerify(exactly = 0) { database.updateScenario(any(), any(), any()) }
        } finally { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    }

    @Test fun `a new unsaved rule can be debugged before it exists in the scene rule list`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val edition = edition(emptyList())
        val newId = Identifier(tempId = 10)
        val draft = original.copy(id = newId, actions = listOf(Pause(Identifier(tempId = 11), newId, "Wait", 0, 10)))
        edition.startEventEdition(draft)
        val model = RuleDebugViewModel(edition, processing, database, draft)
        try {
            assertEquals(draft, model.state.value.event)
            assertEquals(RuleDebugMode.SINGLE, model.state.value.mode)
            assertTrue(edition.editionState.getAllEditedEvents().isEmpty())
            assertTrue(model.finishEdition(false))
            assertEquals(draft, edition.editionState.getEditedEvent())
            coVerify(exactly = 0) { database.updateScenario(any(), any(), any()) }
        } finally { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    }

    @Test fun `debug action edits return to the rule draft and can still be discarded by the rule editor`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val edition = edition(listOf(original, other)); edition.startEventEdition(original)
        val model = RuleDebugViewModel(edition, processing, database, original)
        try {
            @Suppress("UNCHECKED_CAST")
            val state = RuleDebugSession::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
                .get(model.session) as MutableStateFlow<RuleDebugState>
            state.value = model.state.value.copy(initialized = true, phase = RuleDebugPhase.ACTIONS)
            assertTrue(model.beginEdit(RuleDebugEdit.CURRENT))
            val action = model.state.value.currentAction!!
            model.startActionEdition(action); edition.updateEditedAction(action.copyBase(name = "Edited in debugger")); model.upsertEditedAction()
            assertTrue(model.finishEdition(true))
            assertEquals("Edited in debugger", edition.editionState.getEditedEvent()!!.actions.single().name)
            assertTrue(edition.editionState.editedEventState.first().hasChanged)
            edition.stopEventEdition()
            assertEquals(listOf(original, other), edition.editionState.getAllEditedEvents())
            coVerify(exactly = 0) { database.updateScenario(any(), any(), any()) }
        } finally { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    }
}
