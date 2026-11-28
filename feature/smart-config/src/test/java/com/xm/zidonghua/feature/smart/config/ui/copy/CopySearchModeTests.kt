package com.xm.zidonghua.feature.smart.config.ui.copy

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.*
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.model.*
import com.xm.zidonghua.feature.smart.config.ui.copy.action.*
import com.xm.zidonghua.feature.smart.config.ui.copy.condition.*
import io.mockk.every
import io.mockk.mockk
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
@Config(sdk = [29], application = Application::class)
class CopySearchModeTests {
    private val models = mutableListOf<ViewModel>()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanup() { models.forEach { it.viewModelScope.cancel() }; Dispatchers.resetMain() }

    private fun <T> TestScope.verifySearch(
        state: StateFlow<T?>,
        search: (String?) -> Unit,
        names: (T) -> List<String>,
    ) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { state.collect() }
        runCurrent()
        val all = state.value!!
        assertEquals(1, names(all).size)
        for (query in listOf("", "  ")) {
            search(query); runCurrent(); assertTrue(names(state.value!!).isEmpty())
        }
        search("m"); runCurrent()
        val sameResults = state.value!!
        search("ma"); runCurrent()
        assertEquals(names(sameResults), names(state.value!!))
        assertNotEquals(sameResults, state.value)
        search("  mAtCh  "); runCurrent()
        assertEquals(names(all), names(state.value!!))
        search("missing"); runCurrent(); assertTrue(names(state.value!!).isEmpty())
        search(""); runCurrent(); assertTrue(names(state.value!!).isEmpty())
        search(null); runCurrent(); assertEquals(all, state.value)
    }

    @Test fun `action copy only shows search matches after nonblank input`() = runTest {
        val action = Pause(Identifier(databaseId = 2), Identifier(databaseId = 1), "Match action", 0, 100)
        val source = mockk<GetActionsForCopyUseCase>()
        every { source() } returns flowOf(ActionsForCopy(listOf(action), emptyList(), emptyList()))
        val edition = mockk<EditionRepository>(relaxed = true) { every { sceneNamesForDisplay } returns flowOf(emptyMap()) }
        val model = ActionCopyViewModel(context, source, mockk(relaxed = true), edition)
        models += model
        verifySearch(model.uiState, model::updateSearchQuery) { state ->
            state.items.filterIsInstance<ActionCopyItem.ActionItem>().map { it.uiAction.name }
        }
    }

    @Test fun `condition copy only shows search matches after nonblank input`() = runTest {
        val condition = TriggerCondition.OnTimerReached(Identifier(databaseId = 2), Identifier(databaseId = 1), "Match timer", 100, false)
        val screenSource = mockk<GetScreenConditionsForCopyUseCase>()
        val triggerSource = mockk<GetTriggerConditionsForCopyUseCase>()
        every { screenSource() } returns flowOf(ConditionsForCopy<ScreenCondition>(emptyList(), emptyList(), emptyList()))
        every { triggerSource() } returns flowOf(ConditionsForCopy(listOf(condition), emptyList(), emptyList()))
        val model = ConditionCopyViewModel(context, screenSource, triggerSource, mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true))
        models += model
        model.setCopyListType(triggerConditions = true)
        verifySearch(model.uiState, model::updateSearchQuery) { state ->
            state.items.filterIsInstance<ConditionCopyItem.ConditionItem>().map { it.uiCondition.name }
        }
    }
}
