package com.xm.zidonghua.scenarios.viewmodel

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityService
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class ScenarioReplacementTests {
    private val cleanup = CompletableDeferred<Unit>()
    private val service = mockk<LocalAccessibilityService>(relaxed = true)
    private var connectedService: LocalAccessibilityService? = service
    private val connection = mockk<LocalAccessibilityServiceConnection> {
        every { getLocalService() } answers { connectedService }
    }
    private lateinit var model: ScenarioViewModel

    @Before fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        coEvery { service.stopScenarioAndAwait() } coAnswers { cleanup.await() }
        model = ScenarioViewModel(
            mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), connection, mockk(relaxed = true),
        )
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `smart replacement cannot start while previous projection is being released`() = runTest {
        verifyReplacement {
            model.loadSmartScenario(ApplicationProvider.getApplicationContext(), -1, Intent(), mockk(relaxed = true))
        }
        verify(exactly = 1) { service.startSmartScenario(any(), any(), any()) }
    }

    @Test fun `screenless replacement also waits for the previous session`() = runTest {
        verifyReplacement {
            model.loadSmartScenario(ApplicationProvider.getApplicationContext(), 0, null, mockk(relaxed = true))
        }
        verify(exactly = 1) { service.startSmartScenario(0, null, any()) }
    }

    @Test fun `service disconnect during cleanup prevents stale service startup`() = runTest {
        val load = async {
            model.loadSmartScenario(ApplicationProvider.getApplicationContext(), -1, Intent(), mockk(relaxed = true))
        }
        runCurrent()
        connectedService = null
        cleanup.complete(Unit)
        runCurrent()
        assertFalse(load.await())
        verifyNoStarts()
    }

    @Test fun `explicit smart configuration passes its intent only after cleanup`() = runTest {
        verifyReplacement {
            model.loadSmartScenario(ApplicationProvider.getApplicationContext(), 0, null, mockk(relaxed = true), openConfiguration = true)
        }
        verify(exactly = 1) { service.startSmartScenario(0, null, any(), true) }
        verify(exactly = 0) { service.startSmartScenario(any(), any(), any(), false) }
    }

    private suspend fun kotlinx.coroutines.test.TestScope.verifyReplacement(load: suspend () -> Boolean) {
        val result = async { load() }
        runCurrent()
        assertFalse(result.isCompleted)
        coVerify(exactly = 1) { service.stopScenarioAndAwait() }
        verifyNoStarts()
        cleanup.complete(Unit)
        runCurrent()
        assertTrue(result.await())
    }

    private fun verifyNoStarts() {
        verify(exactly = 0) { service.startSmartScenario(any(), any(), any(), any()) }
    }
}
