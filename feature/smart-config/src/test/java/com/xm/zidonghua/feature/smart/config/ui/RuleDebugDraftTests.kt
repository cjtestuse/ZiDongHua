package com.xm.zidonghua.feature.smart.config.ui

import android.content.Context
import android.graphics.Point
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.domain.*
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.debug.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class RuleDebugDraftTests {
    private fun id(n: Long) = Identifier(databaseId = n)
    private fun action(n: Long) = Pause(id(n), id(10), "Action $n", n.toInt(), 10)
    private val a = action(1); private val b = action(2); private val c = action(3)
    private val event = RuleEvent(id(10), id(20), "Draft", AND, listOf(a, b, c))
    private val current = RuleDebugState(event, RuleDebugPhase.ACTIONS, initialized = true, actionIndex = 1)
    private val x = action(4); private val y = action(5)

    @Test fun `switching debug rules retains both edited drafts until an explicit save`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val database = mockk<IRepository>(relaxed = true)
        val scenario = Scenario(id(20), "Scenario", detectionQuality = 600)
        val second = event.copy(id = id(11), name = "Second", priority = 1,
            actions = listOf(action(6).copy(eventId = id(11), priority = 0)))
        coEvery { database.getScenario(20) } returns scenario
        coEvery { database.getRules(20) } returns listOf(event, second)
        coEvery { database.getCounters(20) } returns emptyList()
        coEvery { database.updateScenario(any(), any(), any()) } returns true
        val edition = EditionRepository(database, mockk(relaxed = true))
        edition.startEdition(20)
        val macros = mockk<IRepository> { every { scenarioSummaries } returns flowOf(emptyList()) }
        val model = RuleDebugViewModel(edition, mockk(relaxed = true), macros)
        fun editCurrent(name: String) {
            // The processor/session integration is exercised in core; supply its paused cursor here.
            @Suppress("UNCHECKED_CAST")
            val flow = RuleDebugSession::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
                .get(model.session) as MutableStateFlow<RuleDebugState>
            flow.value = model.state.value.copy(initialized = true, phase = RuleDebugPhase.ACTIONS)
            assertTrue(model.beginEdit(RuleDebugEdit.CURRENT))
            val pending = checkNotNull(model.state.value.currentAction)
            model.startActionEdition(pending)
            edition.updateEditedAction(pending.copyBase(name = name))
            model.upsertEditedAction()
        }
        try {
            assertEquals(RuleDebugMode.SEQUENCE, model.state.value.mode)
            editCurrent("Edited first")
            model.selectSingleRule(second)
            assertEquals(second.id, model.state.value.event.id)
            editCurrent("Edited second")
            model.selectSequence()
            assertEquals("Edited first", model.state.value.event.actions.first().name)
            assertTrue(model.hasChanges())
            coVerify(exactly = 0) { database.updateScenario(any(), any(), any()) }
            assertTrue(model.finishEdition(save = true))
            coVerify(exactly = 1) { database.updateScenario(scenario, match {
                it[0].actions.first().name == "Edited first" && it[1].actions.first().name == "Edited second"
            }, any()) }
        } finally { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    }

    @Test fun `debug editing a saved click changes its preset as one pending action without running it`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val database = mockk<IRepository>(relaxed = true)
        val scene = Scenario(id(20), "Preset debug", 600)
        val click = com.xm.zidonghua.core.domain.model.action.Click(id(1),event.id,"Target",0,80,
            com.xm.zidonghua.core.domain.model.action.Click.PositionType.USER_SELECTED,android.graphics.Point(30,40))
        val rule = event.copy(actions=listOf(click))
        coEvery { database.getScenario(20) } returns scene
        coEvery { database.getRules(20) } returns listOf(rule)
        coEvery { database.getCounters(20) } returns emptyList()
        val edition = EditionRepository(database,mockk(relaxed=true)); edition.startEdition(20)
        val processing = mockk<SmartProcessingRepository>(relaxed=true)
        val macros = mockk<IRepository> { every { scenarioSummaries } returns flowOf(emptyList()) }
        val debug = RuleDebugViewModel(edition,processing,macros)
        val clickEditor = com.xm.zidonghua.feature.smart.config.ui.action.click.ClickViewModel(
            ApplicationProvider.getApplicationContext(),mockk(relaxed=true),edition)
        try {
            @Suppress("UNCHECKED_CAST")
            val flow=RuleDebugSession::class.java.getDeclaredField("mutableState").apply { isAccessible=true }
                .get(debug.session) as MutableStateFlow<RuleDebugState>
            flow.value=debug.state.value.copy(initialized=true,phase=RuleDebugPhase.ACTIONS)
            assertTrue(debug.beginEdit(RuleDebugEdit.CURRENT)); debug.startActionEdition(click)
            clickEditor.selectClickMode(com.xm.zidonghua.core.ui.model.ClickMode.Triple)
            debug.upsertEditedAction()
            val actual=debug.state.value.event.actions.single() as com.xm.zidonghua.core.domain.model.action.Click
            assertEquals(click.id,actual.id); assertEquals(3,actual.repeatCount)
            assertEquals(click.id,debug.state.value.currentAction!!.id)
            assertFalse(debug.state.value.busy)
            coVerify(exactly=0) { database.updateScenario(any(),any(),any()) }
            verify(exactly=0) { processing.startRuleDebug(any(),any(),any(),any(),any()) }
        } finally { debug.viewModelScope.cancel();clickEditor.viewModelScope.cancel();Dispatchers.resetMain() }
    }

    @Test fun `before insertion places the entire template before the pending action`() {
        val (actions, pending) = buildRuleDebugEdit(current, RuleDebugEdit.BEFORE, listOf(x, y))
        assertEquals(listOf(a.id, x.id, y.id, b.id, c.id), actions.map { it.id })
        assertEquals(x.id, pending); assertEquals(actions.indices.toList(), actions.map { it.priority })
    }
    @Test fun `completed edit and either insertion select the new draft instead of a missing execution cursor`() {
        val completed = current.copy(phase = RuleDebugPhase.COMPLETED, actionIndex = event.actions.size,
            history = listOf(RuleDebugActionResult(c, 1)))
        val (edited, editPending) = buildRuleDebugEdit(completed, RuleDebugEdit.CURRENT, listOf(x))
        assertEquals(listOf(a.id, b.id, x.id), edited.map { it.id }); assertEquals(x.id, editPending)
        val (before, beforePending) = buildRuleDebugEdit(completed, RuleDebugEdit.BEFORE, listOf(x, y))
        assertEquals(listOf(a.id, b.id, x.id, y.id, c.id), before.map { it.id }); assertEquals(x.id, beforePending)
        val (after, afterPending) = buildRuleDebugEdit(completed, RuleDebugEdit.AFTER, listOf(x, y))
        assertEquals(listOf(a.id, b.id, c.id, x.id, y.id), after.map { it.id }); assertEquals(x.id, afterPending)
        val (deleted, deletePending) = buildRuleDebugEdit(completed, RuleDebugEdit.CURRENT, emptyList())
        assertEquals(listOf(a.id, b.id), deleted.map { it.id }); assertNull(deletePending)
    }
    @Test fun `after insertion preserves the current cursor and puts the new block next`() {
        val (actions, pending) = buildRuleDebugEdit(current, RuleDebugEdit.AFTER, listOf(x, y))
        assertEquals(listOf(a.id, b.id, x.id, y.id, c.id), actions.map { it.id }); assertEquals(b.id, pending)
    }
    @Test fun `editing replaces only the pending action and selects the first expanded step`() {
        val (actions, pending) = buildRuleDebugEdit(current, RuleDebugEdit.CURRENT, listOf(x, y))
        assertEquals(listOf(a.id, x.id, y.id, c.id), actions.map { it.id }); assertEquals(x.id, pending)
    }
    @Test fun `deleting pending action selects its successor without replaying completed actions`() {
        val (actions, pending) = buildRuleDebugEdit(current, RuleDebugEdit.CURRENT, emptyList())
        assertEquals(listOf(a.id, c.id), actions.map { it.id }); assertEquals(c.id, pending)
    }
    @Test fun `deleting final pending action leaves no matching cursor`() {
        val (actions, pending) = buildRuleDebugEdit(current.copy(actionIndex = 2), RuleDebugEdit.CURRENT, emptyList())
        assertEquals(listOf(a.id, b.id), actions.map { it.id }); assertFalse(actions.any { it.id == pending })
    }
    @Test fun `deleting an uncommitted insertion leaves the draft and cursor unchanged`() {
        val (actions, pending) = buildRuleDebugEdit(current, RuleDebugEdit.BEFORE, emptyList())
        assertEquals(event.actions.map { it.id }, actions.map { it.id }); assertEquals(b.id, pending)
    }
    @Test fun `debug starts once with unsaved actions and counters and never persists them`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val database = mockk<IRepository>(relaxed = true)
        val processing = mockk<SmartProcessingRepository>(relaxed = true)
        val macros = mockk<IRepository>(relaxed = true)
        every { macros.scenarioSummaries } returns flowOf(emptyList())
        val scenario = Scenario(id(20), "Scenario", detectionQuality = 600)
        coEvery { database.getScenario(20) } returns scenario
        coEvery { database.getRules(20) } returns listOf(event)
        coEvery { database.getCounters(20) } returns emptyList()
        val edition = EditionRepository(database, mockk(relaxed = true))
        edition.startEdition(20); edition.startEventEdition(event)
        val unsaved = b.copy(name = "Unsaved action")
        edition.updateActionsOrder(listOf(a, unsaved, c))
        edition.addNewCounter(Counter("draftCounter", 7.0, id(20)))
        val model = RuleDebugViewModel(edition, processing, macros)
        try {
            val context = ApplicationProvider.getApplicationContext<Context>()
            model.start(context); model.start(context); runCurrent()
            verify(exactly = 1) { processing.startRuleDebug(context, scenario, any(), match {
                it.any { counter -> counter.counterName == "draftCounter" && counter.defaultValue == 7.0 }
            }, match { it.initialEvent.actions.any { action -> action.name == "Unsaved action" } }) }
            assertEquals(RuleDebugPhase.CONDITIONS, model.state.value.phase)
            assertFalse(model.session.next())
            coVerify(exactly = 0) { database.updateScenario(any(), any(), any()) }
            model.stop(); verify(exactly = 1) { processing.stopDetection() }
            assertEquals("Unsaved action", edition.editionState.getEditedEventActions<Action>()!![1].name)
        } finally { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    }

    @Test fun `menu debug saves the selected rule and draft counters only after explicit save`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val database = mockk<IRepository>(relaxed = true)
        val scenario = Scenario(id(20), "Scenario", detectionQuality = 600)
        coEvery { database.getScenario(20) } returns scenario
        coEvery { database.getRules(20) } returns listOf(event)
        coEvery { database.getCounters(20) } returns emptyList()
        coEvery { database.updateScenario(any(), any(), any()) } returns true
        val edition = EditionRepository(database, mockk(relaxed = true))
        edition.startEdition(20); edition.startEventEdition(event)
        val macros = mockk<IRepository> { every { scenarioSummaries } returns flowOf(emptyList()) }
        val model = RuleDebugViewModel(edition, mockk(relaxed = true), macros)
        try {
            assertFalse(model.hasChanges())
            edition.addNewCounter(Counter("NewCounter", 8.0, id(20)))
            edition.updateActionsOrder(listOf(a, b.copy(name = "Edited"), c))
            assertTrue(model.hasChanges())
            coVerify(exactly = 0) { database.updateScenario(any(), any(), any()) }
            assertTrue(model.finishEdition(save = true))
            coVerify(exactly = 1) { database.updateScenario(scenario, match {
                it.single().actions[1].name == "Edited"
            }, match { it.single().counterName == "NewCounter" }) }
            assertNull(edition.editionState.getScenario())
        } finally { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    }

    @Test fun `menu debug discard releases the draft without any database write`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val database = mockk<IRepository>(relaxed = true)
        coEvery { database.getScenario(20) } returns Scenario(id(20), "Scenario", detectionQuality = 600)
        coEvery { database.getRules(20) } returns listOf(event)
        coEvery { database.getCounters(20) } returns emptyList()
        val edition = EditionRepository(database, mockk(relaxed = true))
        edition.startEdition(20); edition.startEventEdition(event)
        val macros = mockk<IRepository> { every { scenarioSummaries } returns flowOf(emptyList()) }
        val model = RuleDebugViewModel(edition, mockk(relaxed = true), macros)
        try {
            edition.updateActionsOrder(listOf(a))
            assertTrue(model.finishEdition(save = false))
            assertNull(edition.editionState.getScenario())
            assertTrue(edition.editionState.getAllEditedEvents().isEmpty())
            coVerify(exactly = 0) { database.updateScenario(any(), any(), any()) }
        } finally { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    }
}
