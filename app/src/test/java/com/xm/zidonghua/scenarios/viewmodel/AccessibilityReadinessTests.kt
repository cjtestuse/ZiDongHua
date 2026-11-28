package com.xm.zidonghua.scenarios.viewmodel

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityService
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[27],application=Application::class)
class AccessibilityReadinessTests {
    private val connectionFlow=MutableStateFlow<LocalAccessibilityService?>(null)
    private val service=mockk<LocalAccessibilityService>(relaxed=true)
    private val connection=mockk<LocalAccessibilityServiceConnection> {
        every { localServiceFlow } returns connectionFlow
        every { getLocalService() } answers { connectionFlow.value }
    }
    private lateinit var model: ScenarioViewModel
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        model=ScenarioViewModel(
            mockk(relaxed=true),mockk(relaxed=true),mockk(relaxed=true),connection,
            mockk(relaxed=true))
    }
    @After fun cleanup() { Dispatchers.resetMain() }
    @Test fun `timeout reports failure instead of claiming startup succeeded`() = runTest {
        assertFalse(model.awaitAccessibilityServiceReady())
        assertEquals(3000,testScheduler.currentTime)
    }
    @Test fun `wait suspends until actual service connection`() = runTest {
        val ready=async { model.awaitAccessibilityServiceReady() }
        runCurrent();advanceTimeBy(700);assertFalse(ready.isCompleted)
        connectionFlow.value=service;runCurrent();assertTrue(ready.await())
    }
    @Test fun `connected service returns immediately`() = runTest {
        connectionFlow.value=service
        assertTrue(model.awaitAccessibilityServiceReady());assertEquals(0,testScheduler.currentTime)
    }
    @Test fun `service disappearing before launch is a failed launch`() = runTest {
        connectionFlow.value=service;assertTrue(model.awaitAccessibilityServiceReady());connectionFlow.value=null
        val context=ApplicationProvider.getApplicationContext<Application>()
        assertFalse(model.loadSmartScenario(context,1,Intent(),mockk(relaxed=true)))
        assertFalse(model.loadSmartScenario(context,0,null,mockk(relaxed=true)))
        verify(exactly=0) { service.startSmartScenario(any(),any(),any()) }
    }
}
