@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.graphics.Point
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialog
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialogContent
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.ContentRuleListBinding
import com.xm.zidonghua.feature.smart.config.databinding.ContentScenarioConfigBinding
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.availability.IsRuleCopyAvailableUseCase
import com.xm.zidonghua.feature.smart.config.ui.counter.config.CountersConfigDialog
import com.xm.zidonghua.feature.smart.config.ui.scenario.config.*
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ConfigurationPlacementTests {
    @Test fun `empty rules exposes shared draft counters without creating a rule or saving a scene`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fixture = Fixture()
        val edition = fixture.edition()
        val copy = mockk<IsRuleCopyAvailableUseCase> { every { this@mockk.invoke() } returns flowOf(false) }
        val model = RuleListViewModel(copy, edition)
        val content = RuleListContent(fixture.app)
        fixture.attach(content, model)
        try {
            val binding = ContentRuleListBinding.bind(fixture.container.getChildAt(0))
            assertTrue(binding.buttonCounters.text.contains("0"))
            binding.buttonCounters.performClick()
            verify { fixture.manager.navigateTo(any(), ofType(CountersConfigDialog::class), any()) }
            edition.addNewCounter(Counter("score", -1.5, Identifier(databaseId = 1)))
            runCurrent()
            assertTrue(binding.buttonCounters.text.contains("1"))
            assertEquals(-1.5, edition.editionState.getCounter("score")!!.defaultValue, 0.0)
            assertNull(edition.editionState.getEditedEvent())
            coVerify(exactly = 0) { fixture.repository.updateScenario(any(), any(), any()) }
        } finally { content.destroy(); model.viewModelScope.cancel(); fixture.close(); Dispatchers.resetMain() }
    }

    @Test fun `advanced settings retain scope and reveal invalid rate while screen applicability refreshes from saved rule draft`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val fixture = Fixture()
        val edition = fixture.edition()
        val display = mockk<DisplayConfigManager>(relaxed = true) {
            every { displayConfig.sizePx } returns Point(1080, 2400)
        }
        val model = ScenarioConfigViewModel(fixture.app, display, edition)
        val content = ScenarioConfigContent(fixture.app)
        fixture.attach(content, model)
        try {
            val binding = ContentScenarioConfigBinding.bind(fixture.container.getChildAt(0))
            assertEquals(View.GONE, binding.advancedOptionsContent.visibility)
            binding.buttonAdvancedOptions.performClick()
            assertEquals(View.VISIBLE, binding.advancedOptionsContent.visibility)
            assertEquals(View.VISIBLE, binding.resolutionUnavailable.visibility)
            assertEquals(View.GONE, binding.detectionQualityCard.visibility)
            // Non-visual scenes can still limit their rule checking rate.
            model.toggleFpsLimiter(); model.setComputeRateInput("2.5"); runCurrent()
            assertTrue(binding.advancedSummary.text.contains("2.5"))
            assertEquals(2.5, edition.editionState.getScenario()!!.computeRate, 0.0)
            binding.buttonAdvancedOptions.performClick()
            model.setComputeRateInput(""); runCurrent()
            assertEquals(View.VISIBLE, binding.advancedOptionsContent.visibility)
            assertNotNull(binding.editFpsLimit.textLayout.error)
            model.setComputeRateInput("3"); runCurrent()
            val rule = edition.editedItemsBuilder.createNewRule(fixture.app)
            edition.startEventEdition(rule)
            val color = edition.editedItemsBuilder.createNewColorCondition(fixture.app, 0xff000000.toInt(), Rect(0, 0, 1, 1))
            edition.updateEditedEvent(rule.copy(conditions = listOf(color)))
            edition.upsertEditedEvent(); runCurrent()
            assertEquals(View.GONE, binding.resolutionUnavailable.visibility)
            assertEquals(View.VISIBLE, binding.detectionQualityCard.visibility)
            assertEquals(View.GONE, binding.seekbarResolution.visibility)
            assertEquals(View.GONE, binding.textSpeed.visibility)
            assertEquals(View.GONE, binding.textPrecision.visibility)
            assertEquals(View.GONE, (binding.textQualityValue.parent as View).visibility)
            assertEquals(fixture.app.getString(R.string.config_native_pixels_description), binding.detectionResolutionDescription.text.toString())
            assertEquals(600, edition.editionState.getScenario()!!.detectionQuality)
            val image = com.xm.zidonghua.core.domain.model.condition.ScreenCondition.Image(
                Identifier(id = -20, asTemporary = true), rule.id, "Image", 4, true, 1, "image.png", Rect(10, 10, 50, 50),
                com.xm.zidonghua.core.domain.model.EXACT)
            edition.startEventEdition(rule.copy(conditions = listOf(color, image)))
            edition.upsertEditedEvent(); runCurrent()
            assertEquals(View.GONE, binding.seekbarResolution.visibility)
            edition.startEventEdition(rule.copy(conditions = listOf(color, image.copy(detectionType = com.xm.zidonghua.core.domain.model.WHOLE_SCREEN))))
            edition.upsertEditedEvent(); runCurrent()
            assertEquals(View.VISIBLE, binding.seekbarResolution.visibility)
            assertEquals(View.VISIBLE, (binding.textQualityValue.parent as View).visibility)
            assertEquals(600, edition.editionState.getScenario()!!.detectionQuality)
            // The scene itself has not been persisted merely to refresh visibility.
            coVerify(exactly = 0) { fixture.repository.updateScenario(any(), any(), any()) }
        } finally { content.destroy(); model.viewModelScope.cancel(); fixture.close(); Dispatchers.resetMain() }
    }

    private class Fixture {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).also {
            it.get().setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme); it.setup().visible()
        }
        val container = FrameLayout(activity.get()).also { activity.get().setContentView(it) }
        val repository = mockk<IRepository>(relaxed = true)
        val manager = mockk<OverlayManager>(relaxed = true)
        suspend fun edition(): EditionRepository {
            coEvery { repository.getScenario(1) } returns Scenario(Identifier(databaseId = 1), "Draft", 600)
            coEvery { repository.getRules(1) } returns emptyList()
            coEvery { repository.getCounters(1) } returns emptyList()
            return EditionRepository(repository, mockk(relaxed = true)).also { assertTrue(it.startEdition(1)) }
        }
        fun attach(content: NavBarDialogContent, model: Any) {
            content.javaClass.getDeclaredField("viewModel\$delegate").apply { isAccessible = true }.set(content, lazy { model })
            val topBar = com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(activity.get()))
            val floating = com.xm.zidonghua.core.ui.databinding.IncludeFloatingActionButtonsBinding.inflate(LayoutInflater.from(activity.get()))
            val actions = com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions(topBar, floating)
            val controller = mockk<NavBarDialog>(relaxed = true) {
                every { listActions } returns actions
                every { topBarBinding } returns topBar
                every { overlayManager } returns manager
                every { debounceInteraction(any()) } answers { firstArg<() -> Unit>().invoke() }
            }
            content.create(controller, container, R.id.page_config); content.start(); content.resume()
        }
        fun close() { activity.pause().stop().destroy() }
    }
}
