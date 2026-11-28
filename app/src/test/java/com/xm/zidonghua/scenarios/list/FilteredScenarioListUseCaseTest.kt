package com.xm.zidonghua.scenarios.list

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.ScenarioStats
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.scenarios.groups.*
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.xm.zidonghua.scenarios.list.sort.*
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class FilteredScenarioListUseCaseTest {
    private val context = isolatedPreferencesContext()
    private val smart = MutableStateFlow<List<ScenarioSummary>>(emptyList())
    private lateinit var grouping: ScenarioGroupingRepository
    private lateinit var sorting: ScenarioSortConfigRepository
    private lateinit var useCase: FilteredScenarioListUseCase

    @Before fun setup() {
        grouping = ScenarioGroupingRepository(context, Dispatchers.IO)
        sorting = ScenarioSortConfigRepository(context, Dispatchers.IO)
        useCase = FilteredScenarioListUseCase(context,
            sorting, grouping,
            mockk<IRepository> { every { scenarioSummaries } returns smart })
    }
    private fun summary(id: Long, name: String, events: Int = 0, last: Long = 0, uses: Long = 0) =
        ScenarioSummary(Identifier(databaseId = id), name, 500, eventCount = events, stats = ScenarioStats(last, uses))
    private suspend fun items() = withTimeout(5000) { useCase.orderedItems.first() }
    private suspend fun names() = items().filterIsInstance<ScenarioListUiState.Item.ScenarioItem>().map { it.displayName }

    @Test fun `empty database loads without fake items`() = runBlocking {
        assertTrue(items().isEmpty())
        assertFalse(useCase.hasAnyScenarios.first())
        assertTrue(useCase.isLoaded.first { it })
    }

    @Test fun `applying a filter draft publishes one complete configuration`() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val observed = async(start = CoroutineStart.UNDISPATCHED) {
            sorting.getSortConfig().onEach { ready.complete(Unit) }.take(2).toList()
        }
        withTimeout(5000) { ready.await() }
        val selection = ScenarioSortConfig(ScenarioSortType.RECENT)
        sorting.setSortConfig(selection)
        assertEquals(listOf(ScenarioSortConfig.DEFAULT, selection), withTimeout(5000) { observed.await() })
        assertEquals(selection, sorting.getSortConfig().first())
    }

    @Test fun `unassigned imported scenes use default group and names sort correctly`() = runBlocking {
        smart.value = listOf(summary(1, "Charlie"), summary(2, "Alpha"), summary(3, "Bravo", events=1))
        sorting.setSortType(ScenarioSortType.NAME)
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), names())
        assertTrue(items().filterIsInstance<ScenarioListUiState.Item.ScenarioItem>().all { it.groupName == context.getString(R.string.default_group_name) })
    }
    @Test fun `group selection distinguishes an empty group from an unassigned scene`() = runBlocking {
        smart.value = listOf(summary(1, "Smart"), summary(2, "Recorded", events=1))
        grouping.assignGroup(ScenarioGroupTarget(1), "Target")
        grouping.selectFilter(ScenarioGroupFilter.Group("Target"))
        assertEquals(listOf("Smart"), names())
        assertTrue(useCase.selectedGroupHasScenarios.first())
        grouping.createGroup("Empty")
        grouping.selectFilter(ScenarioGroupFilter.Group("Empty"))
        assertFalse(useCase.selectedGroupHasScenarios.first())
        assertTrue(useCase.hasAnyScenarios.first())
    }
    @Test fun `cross group case insensitive search emits headers and clearing returns selected group`() = runBlocking {
        smart.value = listOf(summary(1, "Alpha work"), summary(2, "ALPHA home"), summary(3, "Beta"), summary(4, "Alpha recorded", events=1))
        grouping.assignGroup(ScenarioGroupTarget(1), "Work")
        grouping.assignGroup(ScenarioGroupTarget(2), "Home")
        grouping.selectFilter(ScenarioGroupFilter.Group("Work"))
        assertEquals(listOf("Alpha work"), names())
        useCase.updateSearchQuery("alpha")
        assertEquals(setOf("Alpha work", "ALPHA home", "Alpha recorded"), names().toSet())
        assertEquals(setOf("Work", "Home", context.getString(R.string.default_group_name)),
            items().filterIsInstance<ScenarioListUiState.Item.GroupHeader>().map { it.title }.toSet())
        useCase.updateSearchQuery("")
        assertEquals(listOf("Alpha work"), names())
    }
    @Test fun `recent and usage sort preserve summary stats`() = runBlocking {
        smart.value = listOf(summary(1, "A", last=100, uses=50), summary(2, "B", last=300, uses=1), summary(3, "C", last=200, uses=10))
        sorting.setSortType(ScenarioSortType.RECENT)
        assertEquals(listOf("B", "C", "A"), names())
        sorting.setSortType(ScenarioSortType.MOST_USED)
        assertEquals(listOf("A", "C", "B"), names())
        sorting.setSortType(ScenarioSortType.NAME)
        assertEquals(listOf("A", "B", "C"), names())
    }
    @Test fun `summary counts choose filled versus empty cards`() = runBlocking {
        smart.value = listOf(summary(1, "Empty"), summary(2, "Filled", events=3), summary(3, "Direct", events=1))
        assertEquals(1, items().count { it is ScenarioListUiState.Item.ScenarioItem.Empty })
        assertEquals(2, items().count { it is ScenarioListUiState.Item.ScenarioItem.Valid })
    }
    @Test fun `default creation time uses saved timestamps before names ids usage and rule count`() = runBlocking {
        smart.value = listOf(
            summary(900, "A", events=0, last=900, uses=50).copy(createdAtMs=100),
            summary(2, "Z", events=1, last=0, uses=0).copy(createdAtMs=300),
            summary(3, "B", events=2, last=500, uses=10).copy(createdAtMs=200))
        assertEquals(ScenarioSortConfig.DEFAULT, sorting.getSortConfig().first())
        assertEquals(listOf("Z","B","A"),names())
        smart.value = smart.value.map { it.copy(name="Renamed ${it.name}") }
        assertEquals(listOf("Renamed Z","Renamed B","Renamed A"),names())
        assertEquals(ScenarioSortType.CREATED, sorting.getSortConfig().first().type)
    }
    @Test fun `creation time has stable tie order and still respects current group`() = runBlocking {
        smart.value = listOf(summary(1,"Old"), summary(3,"Latest"), summary(2,"Middle"), summary(4,"Other group").copy(createdAtMs=1000))
        grouping.assignGroup(ScenarioGroupTarget(4),"Other")
        sorting.setSortType(ScenarioSortType.CREATED)
        assertEquals(listOf("Latest","Middle","Old"),names())
        grouping.selectFilter(ScenarioGroupFilter.Group("Other"))
        assertEquals(listOf("Other group"),names())
    }

}
