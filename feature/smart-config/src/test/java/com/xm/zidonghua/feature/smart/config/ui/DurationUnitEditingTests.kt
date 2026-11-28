package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import androidx.lifecycle.*
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem as Unit
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.action.pause.PauseViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer.TimerReachedConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.event.EventDialogViewModel
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class DurationUnitEditingTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dispatcher = StandardTestDispatcher()
    private fun id(n: Long) = Identifier(databaseId = n)
    private val timer = TriggerCondition.OnTimerReached(id(4), id(3), "Timer", 500, false)
    private val pause = Pause(id(5), id(3), "Wait", 0, 500)
    private val rule = RuleEvent(id(3), id(1), "Rule", AND, listOf(pause), listOf(timer), cooldownMs = 1000)
    private val repository = mockk<IRepository>(relaxed = true)
    private val edition = EditionRepository(repository, mockk(relaxed = true))
    private val store = ViewModelStore()
    private inline fun <reified T: ViewModel> model(crossinline create: () -> T): T = ViewModelProvider(store, object: ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <V: ViewModel> create(modelClass: Class<V>): V = create() as V
    })[T::class.java]
    @Before fun setup() = runBlocking {
        Dispatchers.setMain(dispatcher)
        every { repository.scenarioSummaries } returns kotlinx.coroutines.flow.flowOf(emptyList())
        coEvery { repository.getScenario(1) } returns Scenario(id(1), "Test", 600)
        coEvery { repository.getRules(1) } returns listOf(rule)
        coEvery { repository.getCounters(1) } returns emptyList()
        assertTrue(edition.startEdition(1)); edition.startEventEdition(rule)
    }
    @After fun cleanup() { store.clear(); Dispatchers.resetMain() }

    @Test fun `timer unit selection preserves numeric text including decimal precision`() = runTest(dispatcher) {
        edition.startConditionEdition(timer)
        val vm = model { TimerReachedConditionViewModel(edition) }
        vm.setDurationInput("1.250")
        for ((unit, ms) in listOf(Unit.Seconds to 1250L, Unit.Minutes to 75000L, Unit.Hours to 4500000L, Unit.Milliseconds to 1L)) {
            vm.setTimeUnit(unit)
            assertEquals("1.250", vm.duration.first())
            assertEquals(ms, edition.editionState.getEditedCondition<TriggerCondition.OnTimerReached>()!!.durationMs)
        }
    }
    @Test fun `empty and overflowing timer input stays visible and invalid across unit changes`() = runTest(dispatcher) {
        edition.startConditionEdition(timer)
        val vm = model { TimerReachedConditionViewModel(edition) }
        for (input in listOf("", "9999999999999999999999999999999")) {
            vm.setDurationInput(input); vm.setTimeUnit(Unit.Hours)
            assertEquals(input, vm.duration.first()); assertTrue(vm.durationError.first())
            assertFalse(vm.conditionCanBeSaved.first())
        }
    }
    @Test fun `pause uses the same keep-number behavior and changing back does not accumulate rounding`() = runTest(dispatcher) {
        edition.startActionEdition(pause)
        val vm = model { PauseViewModel(app, edition) }
        vm.setPauseDurationInput("2.50")
        for ((unit, ms) in listOf(Unit.Seconds to 2500L, Unit.Minutes to 150000L, Unit.Seconds to 2500L)) {
            vm.setTimeUnit(unit); assertEquals("2.50", vm.pauseDuration.first())
            assertEquals(ms, edition.editionState.getEditedAction<Pause>()!!.pauseDuration)
        }
        vm.setPauseDurationInput(""); vm.setTimeUnit(Unit.Hours)
        assertEquals("", vm.pauseDuration.first()); assertTrue(vm.pauseDurationError.first())
    }
    @Test fun `cooldown preserves entered text while updating the saved duration`() = runTest(dispatcher) {
        val vm = model { EventDialogViewModel(app, mockk(relaxed = true), edition) }
        vm.setCooldownInput("2.5"); runCurrent()
        vm.setCooldownTimeUnit(Unit.Minutes); runCurrent()
        assertEquals(150000L, (edition.editionState.getEditedEvent() as RuleEvent).cooldownMs)
        vm.setCooldownTimeUnit(Unit.Seconds); runCurrent()
        assertEquals(2500L, (edition.editionState.getEditedEvent() as RuleEvent).cooldownMs)
    }
    @Test fun `wait presets select an explicit duration without saving or changing normal unit selection`() = runTest(dispatcher) {
        edition.startActionEdition(pause)
        val vm = model { PauseViewModel(app, edition) }
        for (duration in listOf(300L, 500L, 1000L, 2000L)) {
            vm.setDurationPreset(duration)
            assertEquals(Unit.Seconds, vm.selectedUnitItem.first())
            assertEquals(duration, edition.editionState.getEditedAction<Pause>()!!.pauseDuration)
        }
        assertEquals(500L, (edition.editionState.getEditedEventActions<Pause>()!!.single()).pauseDuration)
        vm.setDurationPreset(500)
        vm.setTimeUnit(Unit.Minutes)
        assertEquals("0.5", vm.pauseDuration.first())
        assertEquals(30000L, edition.editionState.getEditedAction<Pause>()!!.pauseDuration)
    }
}
