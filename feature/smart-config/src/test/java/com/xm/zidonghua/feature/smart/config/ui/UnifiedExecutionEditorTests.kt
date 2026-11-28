package com.xm.zidonghua.feature.smart.config.ui

import android.content.Context
import android.graphics.Point
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.xm.zidonghua.feature.smart.config.ui.common.starters.runAfterCaptureReturn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.action.swipe.SwipeViewModel
import com.xm.zidonghua.feature.smart.config.ui.event.EventDialogViewModel
import com.xm.zidonghua.feature.smart.config.ui.scenario.config.ScenarioConfigViewModel
import com.xm.zidonghua.feature.smart.config.ui.common.starters.ScreenCaptureRequests
import io.mockk.*
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.availability.IsActionCopyAvailableUseCase
import com.xm.zidonghua.feature.smart.config.ui.action.brief.SmartActionsBriefViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeChoice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class UnifiedExecutionEditorTests {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val repository=mockk<IRepository>(relaxed=true)
    private val scene=Scenario(Identifier(databaseId=1),"Editor",detectionQuality=600)
    private val event=RuleEvent(Identifier(databaseId=10),scene.id,"Direct",AND,
        actions=listOf(Pause(Identifier(databaseId=11),Identifier(databaseId=10),"Wait",0,1)))
    private lateinit var edition:EditionRepository
    private val models=mutableListOf<ViewModel>()
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { repository.scenarioSummaries } returns kotlinx.coroutines.flow.flowOf(emptyList())
        coEvery {repository.getScenario(1)} returns scene
        coEvery {repository.getRules(1)} returns listOf(event)
        coEvery {repository.getCounters(1)} returns emptyList()
        edition=EditionRepository(repository,mockk(relaxed=true))
    }
    @After fun cleanup() {
        runTest { models.mapNotNull { it.viewModelScope.coroutineContext[Job] }.forEach { it.cancelAndJoin() } }
        Dispatchers.resetMain()
    }
    @Test fun `rule editor saves finite counts and supports direct execution with empty conditions`()=runTest {
        assertTrue(edition.startEdition(1));edition.startEventEdition(event)
        val model=EventDialogViewModel(context,mockk(relaxed=true),edition).also {models+=it}
        model.setRepeatCount(7);runCurrent()
        assertEquals(7,(edition.editionState.getEditedEvent() as RuleEvent).repeatCount)
        assertTrue(edition.editionState.getEditedEvent()!!.isComplete())
        model.toggleInfiniteRepeat();runCurrent()
        assertTrue((edition.editionState.getEditedEvent() as RuleEvent).isRepeatInfinite)
        model.toggleInfiniteRepeat();runCurrent();model.setRepeatCount(0);runCurrent()
        assertFalse(edition.editionState.getEditedEvent()!!.isComplete())
    }
    @Test fun `classic action list preserves editing reordering deletion and copy availability`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val copyAvailable = mockk<IsActionCopyAvailableUseCase>()
        every { copyAvailable() } returns flowOf(true)
        val macros = mockk<IRepository>()
        every { macros.scenarioSummaries } returns flowOf(emptyList())
        val model = SmartActionsBriefViewModel(context, copyAvailable, edition, macros).also { models += it }
        runCurrent()
        assertTrue(model.canCopyActions.first())
        assertTrue(model.getActionTypeChoices().contains(ActionTypeChoice.Pause))
        val second = (model.createAction(context, ActionTypeChoice.Pause) as Pause)
            .copy(name = "Second", pauseDuration = 5)
        model.startActionEdition(second); model.upsertEditedAction(); runCurrent()
        val before = model.actionBriefList.first()
        assertEquals(2, before.size)
        model.updateActionOrder(before.reversed()); runCurrent()
        assertEquals(before.map { it.id }.reversed(), model.actionBriefList.first().map { it.id })
        model.startActionEdition(second); model.removeEditedAction(); runCurrent()
        assertEquals(listOf(event.actions.single().id), model.actionBriefList.first().map { it.id })
    }

    @Test fun `scene count includes the first round and validates its range independently of duration`() = runTest {
        assertTrue(edition.startEdition(1))
        val model=ScenarioConfigViewModel(context,mockk(relaxed=true),edition).also {models+=it}
        assertEquals(1,edition.editionState.getScenario()!!.executionCount)
        model.setExecutionCount(3);runCurrent();assertEquals(3,edition.editionState.getScenario()!!.executionCount)
        model.setExecutionCount(0);runCurrent();assertFalse(edition.editionState.getScenario()!!.isExecutionLimitValid())
        model.toggleInfiniteExecution();runCurrent();assertTrue(edition.editionState.getScenario()!!.isExecutionLimitValid())
        model.toggleInfiniteExecution();model.setExecutionCount(100000);runCurrent()
        assertFalse(edition.editionState.getScenario()!!.isExecutionLimitValid())
    }

    @Test fun `scenario deadline edits persist and validate finite duration`()=runTest {
        assertTrue(edition.startEdition(1))
        val model=ScenarioConfigViewModel(context,mockk(relaxed=true),edition).also {models+=it}
        model.setMaxDuration(9);runCurrent();model.toggleInfiniteDuration();runCurrent()
        assertEquals(9,edition.editionState.getScenario()!!.maxDurationMin)
        assertFalse(edition.editionState.getScenario()!!.isDurationInfinite)
        model.setMaxDuration(0);runCurrent();assertFalse(edition.editionState.getScenario()!!.isExecutionLimitValid())
        model.toggleInfiniteDuration();runCurrent();assertTrue(edition.editionState.getScenario()!!.isExecutionLimitValid())
    }
    @Test fun `swipe repetition survives ordinary action editing and commit`()=runTest {
        assertTrue(edition.startEdition(1));edition.startEventEdition(event)
        val swipe=edition.editedItemsBuilder.createNewSwipe(context).copy(from=Point(10,10),to=Point(20,20),swipeDuration=10)
        edition.startActionEdition(swipe)
        val model=SwipeViewModel(context,edition).also {models+=it}
        model.setRepeatCount(4);model.setRepeatDelay(150);model.toggleInfiniteRepeat();model.setName("Repeated swipe")
        edition.upsertEditedAction()
        val saved=edition.editionState.getEditedEventActions<Action>()!!.filterIsInstance<Swipe>().single()
        assertEquals(4,saved.repeatCount);assertEquals(150L,saved.repeatDelayMs);assertTrue(saved.isRepeatInfinite)
        assertEquals("Repeated swipe",saved.name)
    }
    @Test fun `capture denial dismisses its continuation and cannot be granted later`() {
        val request=ScreenCaptureRequests.create();assertFalse(ScreenCaptureRequests.consume(request))
        ScreenCaptureRequests.grant(request);assertFalse(ScreenCaptureRequests.consume(request))
    }
    @Test fun `capture success is delivered once and independent requests do not share grants`() {
        val first=ScreenCaptureRequests.create();val second=ScreenCaptureRequests.create();ScreenCaptureRequests.grant(first)
        assertTrue(ScreenCaptureRequests.consume(first));assertFalse(ScreenCaptureRequests.consume(first));assertFalse(ScreenCaptureRequests.consume(second))
    }
    @Test fun `projection result activity remains alive while system consent is in foreground`() {
        val component=android.content.ComponentName(context,
            com.xm.zidonghua.feature.smart.config.ui.common.starters.RestartMediaProjectionActivity::class.java)
        val info=context.packageManager.getActivityInfo(component,0)
        assertEquals(0,info.flags and android.content.pm.ActivityInfo.FLAG_NO_HISTORY)
        assertFalse(info.exported)
    }

    @Test fun `capture continuation opens the destination before the parent resumes`() = runTest {
        val owner = TestOwner()
        owner.registry.currentState = Lifecycle.State.CREATED
        var calls = 0
        owner.runAfterCaptureReturn { calls++ }
        runCurrent();assertEquals(1,calls)
        owner.registry.currentState = Lifecycle.State.STARTED
        runCurrent();assertEquals(1,calls)
        owner.registry.currentState = Lifecycle.State.RESUMED
        runCurrent();assertEquals(1,calls)
        owner.registry.currentState = Lifecycle.State.STARTED
        owner.registry.currentState = Lifecycle.State.RESUMED
        runCurrent();assertEquals(1,calls)
        owner.registry.currentState = Lifecycle.State.DESTROYED
    }
    @Test fun `destroyed editor never receives a pending capture continuation`() = runTest {
        val owner = TestOwner()
        owner.registry.currentState = Lifecycle.State.CREATED
        owner.registry.currentState = Lifecycle.State.DESTROYED
        owner.runAfterCaptureReturn { fail("Destroyed editor received capture") }
        runCurrent()
        owner.registry.currentState = Lifecycle.State.DESTROYED
        runCurrent()
    }
    @Test fun `wait unit changes preserve numeric input and decimal edits persist`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        edition.startActionEdition((event.actions.single() as Pause).copy(pauseDuration = 500))
        val model = com.xm.zidonghua.feature.smart.config.ui.action.pause.PauseViewModel(context, edition).also { models += it }
        model.setTimeUnit(com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem.Seconds)
        assertEquals("500", model.pauseDuration.first())
        assertEquals(500000L, edition.editionState.getEditedAction<Pause>()!!.pauseDuration)
        model.setPauseDurationInput("1.5")
        assertEquals(1500L, edition.editionState.getEditedAction<Pause>()!!.pauseDuration)
        model.setPauseDurationInput(""); runCurrent()
        assertFalse(model.isValidAction.first())
        model.setPauseDurationInput("2.25")
        edition.upsertEditedAction(); runCurrent()
        assertEquals(2250L, (edition.editionState.getEditedEventActions<Action>()!!.single() as Pause).pauseDuration)
    }
    @Test fun `timer input supports decimals and invalid input cannot keep a previous valid duration`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val timer = com.xm.zidonghua.core.domain.model.condition.TriggerCondition.OnTimerReached(
            Identifier(databaseId = 20), event.id, "Timer", 500, false)
        edition.startConditionEdition(timer)
        val model = com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer.TimerReachedConditionViewModel(edition).also { models += it }
        model.setTimeUnit(com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem.Seconds)
        assertEquals("500", model.duration.first())
        model.setDurationInput("1.5")
        assertEquals(1500L, edition.editionState.getEditedCondition<com.xm.zidonghua.core.domain.model.condition.TriggerCondition.OnTimerReached>()!!.durationMs)
        model.setDurationInput("9999999999999999999")
        assertFalse(model.conditionCanBeSaved.first())
    }
    @Test fun `cooldown invalid input blocks saving and switching off restores valid editing`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val model = EventDialogViewModel(context, mockk(relaxed = true), edition).also { models += it }
        val collected = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        model.toggleCooldownState(); runCurrent()
        model.setCooldownTimeUnit(com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem.Seconds); runCurrent()
        assertEquals("100", (model.uiState.value as com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState.RuleEvent).cooldownValue)
        model.setCooldownInput("1.5"); runCurrent()
        assertEquals(1500L, (edition.editionState.getEditedEvent() as RuleEvent).cooldownMs)
        model.setCooldownInput(""); runCurrent()
        val invalid = model.uiState.value as com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState.RuleEvent
        assertTrue(invalid.cooldownEnabled); assertTrue(invalid.cooldownError); assertFalse(invalid.canBeSaved)
        assertEquals("", invalid.cooldownValue)
        model.toggleCooldownState(); runCurrent()
        assertTrue(model.uiState.value!!.canBeSaved)
        assertEquals(0L, (edition.editionState.getEditedEvent() as RuleEvent).cooldownMs)
        model.toggleCooldownState(); runCurrent()
        assertEquals(1500L, (edition.editionState.getEditedEvent() as RuleEvent).cooldownMs)
        model.setCooldownInput("0.1"); runCurrent()
        model.toggleCooldownState(); runCurrent(); model.toggleCooldownState(); runCurrent()
        assertEquals(com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem.Seconds,
            (model.uiState.value as com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState.RuleEvent).cooldownUnit)
        collected.cancel()
    }
    @Test fun `frequency invalid input cannot save a previous limit and unit changes preserve the input`() = runTest {
        assertTrue(edition.startEdition(1))
        val model = ScenarioConfigViewModel(context, mockk(relaxed = true), edition).also { models += it }
        model.toggleFpsLimiter(); runCurrent()
        model.setComputeRateInput("2.5"); runCurrent()
        assertEquals(2.5, edition.editionState.getScenario()!!.computeRate, 0.0)
        model.setComputeRateUnit(com.xm.zidonghua.feature.smart.config.ui.scenario.config.ComputeRateUnitDropdownItem.Minute); runCurrent()
        assertEquals(2.5 / 60.0, edition.editionState.getScenario()!!.computeRate, 0.0)
        model.setComputeRateInput("150"); runCurrent()
        assertEquals(2.5, edition.editionState.getScenario()!!.computeRate, 0.0)
        model.setComputeRateInput(""); runCurrent()
        assertFalse(edition.editionState.scenarioState.first { it.value?.computeRate == -1.0 }.canBeSaved)
        model.toggleFpsLimiter(); runCurrent()
        assertEquals(0.0, edition.editionState.getScenario()!!.computeRate, 0.0)
        model.toggleFpsLimiter(); runCurrent()
        assertEquals(2.5, edition.editionState.getScenario()!!.computeRate, 0.0)
    }

    @Test fun `new counter cannot turn a cleared initial value into zero without the user choosing zero`() = runTest {
        assertTrue(edition.startEdition(1))
        val model = com.xm.zidonghua.feature.smart.config.ui.counter.creation.CountersCreationViewModel(edition).also { models += it }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        model.setName("My counter"); runCurrent()
        assertTrue(model.uiState.value!!.canBeSaved)
        model.setStartingValue(Double.NaN); runCurrent()
        assertFalse(model.uiState.value!!.canBeSaved)
        assertNull(model.createCounter())
        model.setStartingValue(-1.5); runCurrent()
        assertTrue(model.uiState.value!!.canBeSaved)
        assertEquals("My counter", model.createCounter())
        assertEquals(-1.5, edition.editionState.getCounter("My counter")!!.defaultValue, 0.0)
    }
    @Test fun `invalid numerical constants and counter defaults cannot be saved to a scene`() {
        val id = Identifier(databaseId = 1)
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFalse(com.xm.zidonghua.core.domain.model.counter.Counter("Counter", invalid, id).isComplete())
            assertFalse(com.xm.zidonghua.core.domain.model.counter.CounterOperationValue.Number(invalid).isComplete())
        }
        assertFalse(event.copy(name = "   ").isComplete())
        assertFalse((event.actions.single() as Pause).copy(name = "   ").isComplete())
    }

    @Test fun `signed numeric comparisons and assignments persist through the shared editor draft`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val operand = com.xm.zidonghua.core.domain.model.counter.CounterOperationValue.Number(-12.5)
        val number = edition.editedItemsBuilder.createNewNumberCondition(context).copy(detectionArea = android.graphics.Rect(0, 0, 40, 40))
        edition.startConditionEdition(number)
        val numberModel = com.xm.zidonghua.feature.smart.config.ui.condition.screen.number.NumberConditionViewModel(context, edition).also { models += it }
        numberModel.setOperationValue(operand); runCurrent()
        edition.upsertEditedCondition()
        assertEquals(operand, (edition.editionState.getEditedEvent()!!.conditions.single() as com.xm.zidonghua.core.domain.model.condition.ScreenCondition.Number).counterValue)
        val counter = com.xm.zidonghua.core.domain.model.condition.TriggerCondition.OnCounterCountReached(
            Identifier(databaseId = 15), event.id, "Counter", "n", com.xm.zidonghua.core.domain.model.counter.ComparisonOperation.EQUALS, operand)
        edition.startConditionEdition(counter)
        val counterModel = com.xm.zidonghua.feature.smart.config.ui.condition.trigger.counter.CounterReachedConditionViewModel(context, edition).also { models += it }
        counterModel.setOperationValue(operand); runCurrent(); edition.upsertEditedCondition()
        val change = edition.editedItemsBuilder.createNewChangeCounter(context).copy(counterName = "n", operation = ChangeCounter.OperationType.SET)
        edition.startActionEdition(change)
        val changeModel = com.xm.zidonghua.feature.smart.config.ui.action.changecounter.ChangeCounterViewModel(context, edition).also { models += it }
        changeModel.setOperationValue(operand); runCurrent(); edition.upsertEditedAction()
        val saved = edition.editionState.getEditedEvent()!!
        assertTrue(saved.isComplete())
        assertEquals(operand, saved.actions.filterIsInstance<ChangeCounter>().single().operationValue)
        assertEquals(operand, saved.conditions.filterIsInstance<com.xm.zidonghua.core.domain.model.condition.TriggerCondition.OnCounterCountReached>().single().counterValue)
    }

    @Test fun `new OCR conditions use defaults appropriate to similarity and confidence`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        assertEquals(90, edition.editedItemsBuilder.createNewTextCondition(context).threshold)
        assertEquals(80, edition.editedItemsBuilder.createNewNumberCondition(context).threshold)
    }

    @Test fun `gesture duration limits reject invalid drafts while keeping the user input for correction`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val swipe = edition.editedItemsBuilder.createNewSwipe(context).copy(from = Point(1, 2), to = Point(3, 4), swipeDuration = 100)
        edition.startActionEdition(swipe)
        val model = SwipeViewModel(context, edition).also { models += it }
        model.setSwipeDuration(60000)
        assertEquals(60000L, edition.editionState.getEditedAction<Swipe>()!!.swipeDuration)
        assertFalse(edition.editionState.getEditedAction<Swipe>()!!.isComplete())
        model.setSwipeDuration(0)
        assertFalse(edition.editionState.getEditedAction<Swipe>()!!.isComplete())
        model.setSwipeDuration(59999)
        assertTrue(edition.editionState.getEditedAction<Swipe>()!!.isComplete())
        val click = edition.editedItemsBuilder.createNewClick(context).copy(position = Point(1, 2), pressDuration = 60000)
        assertFalse(click.isComplete())
        assertTrue(click.copy(pressDuration = 1).isComplete())
        edition.startActionEdition(click.copy(pressDuration = 1))
        val clickModel = com.xm.zidonghua.feature.smart.config.ui.action.click.ClickViewModel(context, mockk(relaxed = true), edition).also { models += it }
        clickModel.setPressDuration(null)
        assertEquals("", clickModel.uiState.first { it != null }!!.pressDuration)
    }

    @Test fun `screen reuse is shown only when this scene actually checks screen conditions`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val model = EventDialogViewModel(context, mockk(relaxed = true), edition).also { models += it }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        runCurrent()
        assertFalse((model.uiState.value as com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState.RuleEvent).hasScreenChecks)
        val color = edition.editedItemsBuilder.createNewColorCondition(context, 0xff000000.toInt(), android.graphics.Rect(0, 0, 1, 1))
        edition.updateEditedEvent(event.copy(conditions = listOf(color)))
        runCurrent()
        assertTrue((model.uiState.value as com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState.RuleEvent).hasScreenChecks)
    }

    @Test fun `screen reuse remains applicable to direct rules when another scene rule has a visual condition`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val color = edition.editedItemsBuilder.createNewColorCondition(context, 0xff000000.toInt(), android.graphics.Rect(0, 0, 1, 1))
        edition.updateEditedEvent(event.copy(conditions = listOf(color)))
        edition.upsertEditedEvent()
        val direct = event.copy(id = Identifier(tempId = 20), name = "Direct sibling")
        edition.startEventEdition(direct)
        val model = EventDialogViewModel(context, mockk(relaxed = true), edition).also { models += it }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        runCurrent()
        assertTrue((model.uiState.value as com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState.RuleEvent).hasScreenChecks)
        assertTrue(edition.editionState.getEditedEvent()!!.conditions.isEmpty())
    }

    @Test fun `rule overrides follow live scene defaults and survive copying without changing siblings`() = runTest {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val model = EventDialogViewModel(context, mockk(relaxed = true), edition).also { models += it }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        runCurrent()
        fun state() = model.uiState.value as com.xm.zidonghua.feature.smart.config.ui.event.EventDialogUiState.RuleEvent
        assertNull(state().randomize); assertFalse(state().sceneRandomize)
        model.setRandomization(true); runCurrent()
        assertEquals(true, state().randomize); assertFalse(state().sceneRandomize)
        edition.updateEditedScenario(scene.copy(randomize = true)); runCurrent()
        model.setRandomization(false); runCurrent()
        assertEquals(false, state().randomize); assertTrue(state().sceneRandomize)
        val copied = edition.editedItemsBuilder.createNewRuleFrom(edition.editionState.getEditedEvent()!!)
        assertEquals(false, copied.randomize)
        assertNotEquals(event.id, copied.id)
        model.setRandomization(null); runCurrent()
        assertNull(state().randomize); assertTrue(state().sceneRandomize)
        assertNull(event.randomize)
    }

    private class TestOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

}
