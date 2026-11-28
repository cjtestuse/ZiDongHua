package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.os.Looper
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialog
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.availability.IsRuleCopyAvailableUseCase
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.RuleListContent
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.RuleListViewModel
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29], application=Application::class)
class EmptyScenarioEntryTests {
    @Test fun `empty rules page stays empty across render resume and tab switches without navigating`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val app=ApplicationProvider.getApplicationContext<Application>()
        val activity=Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java)
        activity.get().setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme)
        activity.setup().visible()
        val context=activity.get()
        val container=FrameLayout(context)
        context.setContentView(container)
        val repository=mockk<IRepository>(relaxed=true)
        coEvery { repository.getScenario(1) } returns Scenario(Identifier(databaseId=1),"Unconfigured",600)
        coEvery { repository.getRules(1) } returns emptyList()
        coEvery { repository.getCounters(1) } returns emptyList()
        val edition=EditionRepository(repository,mockk(relaxed=true))
        assertTrue(edition.startEdition(1))
        val copy=mockk<IsRuleCopyAvailableUseCase> { every { this@mockk.invoke() } returns flowOf(false) }
        val model=RuleListViewModel(copy,edition)
        val overlays=mockk<OverlayManager>(relaxed=true)
        val topBar=com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(context))
        val floating=com.xm.zidonghua.core.ui.databinding.IncludeFloatingActionButtonsBinding.inflate(LayoutInflater.from(context))
        val actions=com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions(topBar,floating)
        val controller=mockk<NavBarDialog>(relaxed=true) {
            every { topBarBinding } returns topBar
            every { listActions } returns actions
            every { overlayManager } returns overlays
        }
        val content=RuleListContent(app)
        RuleListContent::class.java.getDeclaredField("viewModel\$delegate")
            .apply { isAccessible=true }.set(content,lazy { model })
        try {
            content.create(controller,container,R.id.page_rules)
            repeat(3) {
                content.start();content.resume();runCurrent();shadowOf(Looper.getMainLooper()).idle();runCurrent()
                assertEquals(android.view.View.VISIBLE,container.findViewById<android.view.View>(com.xm.zidonghua.core.ui.R.id.empty).visibility)
                assertEquals(android.view.View.GONE,container.findViewById<android.view.View>(com.xm.zidonghua.core.ui.R.id.loading).visibility)
                verify(exactly=0) { overlays.navigateTo(any(),any(),any()) }
                assertEquals(android.view.View.VISIBLE, floating.root.visibility)
                assertNull(edition.editionState.getEditedEvent())
                assertTrue(edition.editionState.editedRulesState.first().value!!.isEmpty())
                coVerify(exactly=0) { repository.updateScenario(any(),any(),any()) }
                content.pause();content.stop();runCurrent()
                assertEquals(android.view.View.GONE, floating.root.visibility)
            }
        } finally {
            content.destroy();model.viewModelScope.cancel();activity.pause().stop().destroy();Dispatchers.resetMain()
        }
    }
}
