package com.xm.zidonghua.feature.smart.config.ui.counter

import android.app.Application
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogCounterCreationBinding
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.counter.GetCounterReadReferencesUseCase
import com.xm.zidonghua.feature.smart.config.domain.usecase.counter.GetCounterWriteReferencesUseCase
import com.xm.zidonghua.feature.smart.config.domain.usecase.counter.ReplaceCounterUseCase
import com.xm.zidonghua.feature.smart.config.ui.counter.config.*
import com.xm.zidonghua.feature.smart.config.ui.counter.creation.*
import com.xm.zidonghua.feature.smart.config.ui.counter.selection.CounterSelectionDialog
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class CounterNavigationTests {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.ScenarioConfigTheme)

    private val attached = mutableListOf<BaseOverlay>()
    private val models = mutableListOf<ViewModel>()
    private suspend fun cleanup() {
        val jobs = attached.mapNotNull { it.lifecycleScope.coroutineContext[Job] } + models.mapNotNull { it.viewModelScope.coroutineContext[Job] }
        attached.forEach { (it.lifecycle as LifecycleRegistry).currentState = Lifecycle.State.DESTROYED }
        jobs.forEach { it.cancelAndJoin() }
        Dispatchers.resetMain()
    }

    private fun inject(target: Any, owner: Class<*>, name: String, value: Any) {
        owner.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
    }

    private fun attach(dialog: BaseOverlay, manager: OverlayManager) {
        attached += dialog
        dialog.context = context
        inject(dialog, BaseOverlay::class.java, "overlayManager\$delegate", lazy { manager })
        (dialog.lifecycle as LifecycleRegistry).currentState = Lifecycle.State.RESUMED
    }

    private suspend fun edition(): EditionRepository {
        val repository = mockk<IRepository>(relaxed = true)
        coEvery { repository.getScenario(1) } returns Scenario(Identifier(databaseId = 1), "Draft", 600)
        coEvery { repository.getRules(1) } returns emptyList()
        coEvery { repository.getCounters(1) } returns emptyList()
        return EditionRepository(repository, mockk(relaxed = true)).also { assertTrue(it.startEdition(1)) }
    }

    @Test fun `creating from a selector chooses the counter after closing both child screens`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val calls = mutableListOf<String>()
            val manager = mockk<OverlayManager>(relaxed = true)
            every { manager.runNavigationTransaction(any()) } answers { firstArg<() -> Unit>().invoke() }
            every { manager.navigateUp(any()) } answers { calls += "back"; true }
            val selector = CounterSelectionDialog { calls += "selected:$it" }
            attach(selector, manager)
            val creationSlot = slot<com.xm.zidonghua.core.common.overlays.base.Overlay>()
            every { manager.navigateTo(any(), capture(creationSlot), any()) } just Runs
            selector.javaClass.getDeclaredMethod("showCounterCreationDialog").apply { isAccessible = true }.invoke(selector)
            val creation = creationSlot.captured as CounterCreationDialog
            val edition = edition()
            attach(creation, manager)
            inject(creation, CounterCreationDialog::class.java, "viewModel\$delegate", lazy { CountersCreationViewModel(edition).also { models += it } })
            val root = creation.javaClass.getDeclaredMethod("onCreateView").apply { isAccessible = true }.invoke(creation) as View
            val binding = DialogCounterCreationBinding.bind(root)
            binding.fieldName.textField.setText("score")
            binding.layoutTopBar.buttonSave.performClick()
            assertEquals(listOf("back", "back", "selected:score"), calls)
            assertNotNull(edition.editionState.getCounter("score"))
        } finally { cleanup() }
    }

    @Test fun `invalid counter creation stays on the editor without selecting anything`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val manager = mockk<OverlayManager>(relaxed = true)
            val selected = mutableListOf<String>()
            val dialog = CounterCreationDialog { selected += it }
            attach(dialog, manager)
            val model = CountersCreationViewModel(edition()).also { models += it }
            inject(dialog, CounterCreationDialog::class.java, "viewModel\$delegate", lazy { model })
            val root = dialog.javaClass.getDeclaredMethod("onCreateView").apply { isAccessible = true }.invoke(dialog) as View
            DialogCounterCreationBinding.bind(root).fieldName.textField.setText("   ")
            DialogCounterCreationBinding.bind(root).layoutTopBar.buttonSave.performClick()
            assertTrue(selected.isEmpty())
            verify(exactly = 0) { manager.navigateUp(any()) }
        } finally { cleanup() }
    }

    @Test fun `back cancels counter replacement before leaving the management screen`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            // Exercise real replacement state; mocking this final ViewModel was order-dependent
            // under Robolectric and occasionally called a method on an uninitialized mock.
            val edition = edition()
            edition.addNewCounter(Counter("score", 0.0, Identifier(databaseId = 1)))
            val model = CountersConfigViewModel(context, GetCounterReadReferencesUseCase(edition),
                GetCounterWriteReferencesUseCase(edition), ReplaceCounterUseCase(edition), edition).also { models += it }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
            val item = (model.getUiState() as CountersUiState.Loaded).counterItems.single()
            model.selectForReplacement(item)
            assertTrue(model.getUiState() is CountersUiState.Replacing)
            val manager = mockk<OverlayManager>(relaxed = true)
            every { manager.navigateUp(any()) } returns true
            val dialog = CountersConfigDialog()
            attach(dialog, manager)
            inject(dialog, CountersConfigDialog::class.java, "viewModel\$delegate", lazy { model })
            dialog.back()
            assertTrue(model.getUiState() is CountersUiState.Loaded)
            verify(exactly = 0) { manager.navigateUp(any()) }
            dialog.back()
            verify(exactly = 1) { manager.navigateUp(any()) }
            assertNotNull(edition.editionState.getCounter("score"))
        } finally { cleanup() }
    }
}
