package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.GetActionsForCopyUseCase
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.availability.IsActionCopyAvailableUseCase
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.model.ActionsForCopy
import com.xm.zidonghua.feature.smart.config.ui.action.brief.SmartActionsBriefViewModel
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.UiAction
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.toUiAction
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getActionDescription
import com.xm.zidonghua.feature.smart.config.ui.debug.RuleDebugViewModel
import com.xm.zidonghua.feature.smart.config.ui.copy.action.ActionCopyItem
import com.xm.zidonghua.feature.smart.config.ui.copy.action.ActionCopyViewModel
import com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState
import com.xm.zidonghua.feature.smart.config.ui.event.EventDialogViewModel
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class SceneReferenceLabelTests {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val target = Identifier(databaseId = 9)
    private val scene = Scenario(Identifier(databaseId = 1), "Owner", 600)
    private val call = RunScene(Identifier(databaseId = 3), Identifier(databaseId = 2), "My custom action", 0, target, "Old target")
    private val rule = RuleEvent(call.eventId, scene.id, "Rule", AND, actions = listOf(call))
    private val summaries = MutableStateFlow(listOf(ScenarioSummary(target, "Current target", 600, eventCount = 1)))
    private val repository = mockk<IRepository>(relaxed = true) { every { scenarioSummaries } returns summaries }
    private val models = mutableListOf<ViewModel>()
    private lateinit var edition: EditionRepository
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        coEvery { repository.getScenario(1) } returns scene
        coEvery { repository.getRules(1) } returns listOf(rule)
        coEvery { repository.getCounters(1) } returns emptyList()
        edition = EditionRepository(repository, mockk(relaxed = true))
    }
    @After fun cleanup() {
        runTest { models.mapNotNull { it.viewModelScope.coroutineContext[Job] }.forEach { it.cancelAndJoin() } }
        Dispatchers.resetMain()
    }
    private suspend fun begin() { assertTrue(edition.startEdition(1)); edition.startEventEdition(rule) }
    private fun rename() { summaries.value = listOf(summaries.value.single().copy(name = "Renamed target")) }

    @Test fun `label resolution preserves the original action and custom name`() {
        val ui = call.toUiAction(context, rule, sceneNames = mapOf(target to "Current target"))
        assertTrue(ui.description.contains("Current target"))
        assertFalse(ui.description.contains("Old target"))
        assertSame(call, ui.action)
        assertEquals("My custom action", ui.name)
        assertEquals("Old target", call.targetScenarioName)
    }
    @Test fun `open action list refreshes a renamed target without rewriting the draft`() = runTest {
        begin()
        val available = mockk<IsActionCopyAvailableUseCase>()
        every { available() } returns flowOf(true)
        val model = SmartActionsBriefViewModel(context, available, edition, repository).also { models += it }
        var item: UiAction? = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.actionBriefList.collect { item = it.single().data as UiAction } }
        runCurrent(); assertTrue(item!!.description.contains("Current target"))
        rename(); runCurrent(); assertTrue(item!!.description.contains("Renamed target"))
        model.updateActionOrder(model.actionBriefList.first()); runCurrent()
        assertEquals(call, edition.editionState.getEditedEventActions<RunScene>()!!.single())
    }
    @Test fun `rule preview and copy list use live target labels while copies keep their configured identity`() = runTest {
        begin()
        val editor = EventDialogViewModel(context, mockk(relaxed = true), edition).also { models += it }
        val debugger = RuleDebugViewModel(edition, mockk(relaxed = true), repository).also { models += it }
        val source = mockk<GetActionsForCopyUseCase>()
        every { source() } returns flowOf(ActionsForCopy(listOf(call), emptyList(), emptyList()))
        val copies = ActionCopyViewModel(context, source, mockk(relaxed = true), edition).also { models += it }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { editor.uiState.collect() }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { copies.uiState.collect() }
        runCurrent(); rename(); runCurrent()
        val preview = (editor.uiState.value as EventDialogUiState.RuleEvent).actionsItems.single()
        assertTrue(preview.description.contains("Renamed target"))
        assertTrue(call.getActionDescription(context, rule, false, debugger.sceneNamesForDisplay.first())
            .contains("Renamed target"))
        val copy = copies.uiState.value!!.items.filterIsInstance<ActionCopyItem.ActionItem>().single().uiAction
        assertTrue(copy.description.contains("Renamed target"))
        assertSame(call, copy.action)
    }
}
