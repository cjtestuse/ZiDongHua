package com.xm.zidonghua.scenarios.creation

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.scenarios.groups.*
import com.xm.zidonghua.scenarios.list.copy.ScenarioCopyViewModel
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ScenarioSaveAndCopyTests {
    private val context = isolatedPreferencesContext()
    private val smart = mockk<IRepository>()
    private val display = mockk<DisplayConfigManager>()
    private lateinit var groups: ScenarioGroupingRepository
    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        groups = ScenarioGroupingRepository(context, Dispatchers.IO)
        every { display.displayConfig } returns com.xm.zidonghua.core.display.config.DisplayConfig(android.graphics.Point(1280, 2856), android.content.res.Configuration.ORIENTATION_PORTRAIT, 0, emptyMap())
    }
    @After fun cleanup() = Dispatchers.resetMain()

    @Test fun `ordinary creation assigns inserted ID instead of insertion placeholder`() = runBlocking {
        groups.createGroup("Chosen")
        coEvery { smart.addScenario(any()) } returns 99L
        val model = ScenarioCreationViewModel(context, smart, display, groups)
        model.availableGroups.first { it.isNotEmpty() }
        model.setInitialGroup("Chosen")
        model.setName("New scene")
        val earliestCreation=System.currentTimeMillis()
        model.saveScenario()
        withTimeout(5000) { model.creationState.first { it == CreationState.SAVED } }
        coVerify(exactly=1) { smart.addScenario(match { it.name == "New scene" && it.isDurationInfinite && !it.randomize && it.createdAtMs in earliestCreation..System.currentTimeMillis() }) }
        assertEquals(mapOf("scene:99" to "Chosen"), groups.assignments.first())
        assertEquals(ScenarioGroupFilter.Group("Chosen"), groups.selectedFilter.first())
    }

    @Test fun `whitespace names cannot create scenes`() = runBlocking {
        run {
            val model = ScenarioCreationViewModel(context, smart, display, groups)
            model.setName(" \t ")
            assertTrue(model.nameError.first())
            assertEquals(CreationState.CONFIGURING_INVALID, model.creationState.first())
            model.saveScenario()
            coVerify(exactly = 0) { smart.addScenario(any()) }
            model.setName("Named")
            assertEquals(CreationState.CONFIGURING, model.creationState.first())
        }
    }

    @Test fun `creating a scene trims incidental edge whitespace without removing internal spaces`() = runBlocking {
        coEvery { smart.addScenario(any()) } returns 91L
        val model = ScenarioCreationViewModel(context, smart, display, groups)
        model.setName("  My workflow  ")
        model.saveScenario()
        withTimeout(5000) { model.creationState.first { it == CreationState.SAVED } }
        coVerify { smart.addScenario(match { it.name == "My workflow" }) }
    }

    @Test fun `copy rejects whitespace and preserves a meaningful trimmed name`() = runBlocking {
        val model = ScenarioCopyViewModel(Dispatchers.Main, Dispatchers.IO, smart, groups)
        model.setCopyName("   ")
        assertTrue(model.copyNameError.first())
        model.copyScenario(5) { fail("Blank name must not save") }
        coVerify(exactly = 0) { smart.addScenarioCopy(any(), any()) }
        coEvery { smart.addScenarioCopy(5, "My copy") } returns 92L
        val done = CompletableDeferred<Unit>()
        model.setCopyName("  My copy  ")
        model.copyScenario(5) { done.complete(Unit) }
        withTimeout(5000) { done.await() }
    }
    @Test fun `smart rename preserves full events counters and compute rate`() = runBlocking {
        val old = Scenario(Identifier(databaseId=5), "Before", 640, computeRate=12.5, randomize=true, keepScreenOn=true, createdAtMs=123456789L)
        val events = listOf(mockk<RuleEvent>())
        val counters = listOf(mockk<Counter>())
        coEvery { smart.getScenario(5) } returns old
        every { smart.getRulesFlow(5) } returns flowOf(events)
        coEvery { smart.getCounters(5) } returns counters
        coEvery { smart.updateScenario(any(), any(), any()) } returns true
        val model = ScenarioCreationViewModel(context, smart, display, groups)
        model.availableGroups.first { it.isNotEmpty() }
        model.setEditionScenario(5, "Before", null)
        model.setName("After")
        model.saveScenario()
        withTimeout(5000) { model.creationState.first { it == CreationState.SAVED } }
        coVerify { smart.updateScenario(old.copy(name="After"), events, counters) }
    }
    @Test fun `failed smart update returns to editing and does not move its group`() = runBlocking {
        groups.assignGroup(ScenarioGroupTarget(5), "Original")
        groups.createGroup("Destination")
        coEvery { smart.getScenario(5) } returns Scenario(Identifier(databaseId=5), "Before", 500)
        every { smart.getRulesFlow(5) } returns flowOf(emptyList())
        coEvery { smart.getCounters(5) } returns emptyList()
        coEvery { smart.updateScenario(any(), any(), any()) } returns false
        val model = ScenarioCreationViewModel(context, smart, display, groups)
        model.availableGroups.first { it.isNotEmpty() }
        model.setEditionScenario(5, "Before", "Destination")
        model.saveScenario()
        withTimeout(5000) { model.creationState.first { it == CreationState.CONFIGURING } }
        assertEquals("Original", groups.assignments.first()["scene:5"])
    }
    @Test fun `copy inherits group using its new ID and completes once`() = runBlocking {
        groups.assignGroup(ScenarioGroupTarget(5), "Original")
        coEvery { smart.addScenarioCopy(5, "Copy") } returns 77
        val model = ScenarioCopyViewModel(Dispatchers.Main, Dispatchers.IO, smart, groups)
        model.setCopyName("Copy")
        val completion = CompletableDeferred<Unit>()
        model.copyScenario(5) { completion.complete(Unit) }
        withTimeout(5000) { completion.await() }
        assertEquals("Original", groups.assignments.first()["scene:77"])
        assertEquals("Original", groups.assignments.first()["scene:5"])
        assertFalse(model.isCopying.first { !it })
    }
    @Test fun `missing source copy never completes successfully and can be retried`() = runBlocking {
        coEvery { smart.addScenarioCopy(5, "Copy") } returns null
        val model = ScenarioCopyViewModel(Dispatchers.Main, Dispatchers.IO, smart, groups)
        model.setCopyName("Copy")
        var completed = false
        model.copyScenario(5) { completed = true }
        withTimeout(5000) { model.isCopying.first { !it } }
        assertFalse(completed)
        assertTrue(groups.assignments.first().isEmpty())
        coEvery { smart.addScenarioCopy(5, "Copy") } returns 7
        val success = CompletableDeferred<Unit>()
        model.copyScenario(5) { success.complete(Unit) }
        withTimeout(5000) { success.await() }
    }
}
