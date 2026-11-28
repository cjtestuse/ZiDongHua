package com.xm.zidonghua.scenarios.list

import android.view.LayoutInflater
import android.view.MenuItem
import android.view.ContextThemeWrapper
import androidx.appcompat.widget.SearchView
import com.xm.zidonghua.R
import com.xm.zidonghua.databinding.FragmentScenariosBinding
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ScenarioSearchSynchronizationTests {
    private lateinit var binding: FragmentScenariosBinding
    private lateinit var fragment: ScenarioListFragment
    private lateinit var searchView: SearchView
    private lateinit var searchItem: MenuItem
    private val viewModel = mockk<ScenarioListViewModel>()
    private var input = ScenarioSearchInput(true, "auditdumb")

    @Before fun setUp() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme)
        binding = FragmentScenariosBinding.inflate(LayoutInflater.from(context))
        searchItem = binding.topAppBar.menu.findItem(R.id.action_search)
        searchView = searchItem.actionView as SearchView
        fragment = ScenarioListFragment()
        setField("viewBinding", binding)
        setField("scenariosAdapter", com.xm.zidonghua.scenarios.list.adapter.ScenarioAdapter({}, {}, {}, {}, {}))
        setField("searchMenuItem", searchItem)
        setField("searchView", searchView)
        setField("scenarioListViewModel\$delegate", lazy { viewModel })
        every { viewModel.currentSearchInput } answers { input }
    }

    @Test fun `late list state cannot overwrite characters already typed`() {
        searchItem.expandActionView()
        searchView.setQuery(input.query, false)
        render(isActive = true, query = "aud")
        assertEquals("auditdumb", searchView.query.toString())
        assertTrue(searchItem.isActionViewExpanded)
    }

    @Test fun `late closed state cannot collapse a newly opened search`() {
        input = ScenarioSearchInput(true, "")
        searchItem.expandActionView()
        render(isActive = false, query = "")
        assertTrue(searchItem.isActionViewExpanded)
    }

    @Test fun `clear uses latest input even when the list still has the old query`() {
        input = ScenarioSearchInput(true, "")
        searchItem.expandActionView()
        searchView.setQuery("auditdumb", false)
        render(isActive = true, query = "auditdumb")
        assertEquals("", searchView.query.toString())
    }

    @Test fun `late open state cannot reopen search after explicit close`() {
        input = ScenarioSearchInput(false, "")
        render(isActive = true, query = "auditdumb")
        assertFalse(searchItem.isActionViewExpanded)
        assertEquals("", searchView.query.toString())
    }

    @Test fun `opening search with no query hides existing scenarios and create button`() {
        val item = ScenarioListUiState.Item.ScenarioItem.Valid.Scene(
            com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary(
                com.xm.zidonghua.core.base.identifier.Identifier(databaseId = 1), "Test", 500, eventCount = 1), null, 0, 0)
        val state = ScenarioListUiState(ScenarioListUiState.Menu.Selection(true), listOf(item),
            true, true, true, true, "")
        ScenarioListFragment::class.java.getDeclaredMethod("updateScenarioList", ScenarioListUiState::class.java)
            .apply { isAccessible = true }.invoke(fragment, state)
        assertEquals(android.view.View.GONE, binding.list.visibility)
        assertEquals(android.view.View.GONE, binding.add.visibility)
        assertEquals(android.view.View.GONE, binding.layoutEmpty.visibility)
    }

    @Test fun `back collapses search before the activity fallback can exit`() {
        val callback = ScenarioListFragment::class.java.getDeclaredField("searchBackCallback")
            .apply { isAccessible = true }.get(fragment) as androidx.activity.OnBackPressedCallback
        var exited = false
        val dispatcher = androidx.activity.OnBackPressedDispatcher { exited = true }
        callback.isEnabled = true
        dispatcher.addCallback(callback)
        searchItem.expandActionView()
        dispatcher.onBackPressed()
        assertFalse(searchItem.isActionViewExpanded)
        assertFalse(exited)
    }

    private fun render(isActive: Boolean, query: String) {
        val state = ScenarioListUiState(
            menuUiState = ScenarioListUiState.Menu.Selection(searchEnabled = true),
            listContent = emptyList(), isLoaded = true, hasAnyScenario = true,
            selectedGroupHasScenarios = true, isSearchActive = isActive, searchQuery = query,
        )
        ScenarioListFragment::class.java.getDeclaredMethod("syncSearchUi", ScenarioListUiState::class.java)
            .apply { isAccessible = true }.invoke(fragment, state)
    }

    private fun setField(name: String, value: Any) {
        ScenarioListFragment::class.java.getDeclaredField(name).apply { isAccessible = true }.set(fragment, value)
    }
}
