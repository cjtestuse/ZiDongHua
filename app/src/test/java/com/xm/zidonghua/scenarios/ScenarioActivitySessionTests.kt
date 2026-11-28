package com.xm.zidonghua.scenarios

import android.app.Application
import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import com.xm.zidonghua.R
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.legal.ConsentStore
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityService
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.xm.zidonghua.scenarios.viewmodel.ScenarioViewModel
import dagger.hilt.android.internal.managers.ActivityComponentManager
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ScenarioActivitySessionTests {
    private val service = mockk<LocalAccessibilityService>(relaxed = true)
    private lateinit var model: ScenarioViewModel

    @Before fun setUp() {
        ConsentStore(ApplicationProvider.getApplicationContext()).acceptCurrentVersion()
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val connection = mockk<LocalAccessibilityServiceConnection> {
            every { getLocalService() } returns service
            every { isServiceStarted() } returns true
        }
        val components = mockk<com.xm.zidonghua.core.base.data.AppComponentsProvider> {
            every { automationServiceComponentName } returns android.content.ComponentName(
                "com.xm.zidonghua", "com.xm.zidonghua.ZiDongHuaService")
        }
        model = ScenarioViewModel(
            mockk(relaxed = true), mockk(relaxed = true),
            components, connection, mockk(relaxed = true),
        )
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `creating the main activity leaves the existing session alone`() {
        val controller = activity().create().start().resume()
        verifySessionKept()
        controller.pause().stop().destroy()
    }

    @Test fun `returning from background leaves the existing session alone`() {
        val controller = activity().create().start().resume()
        controller.pause().stop().restart().start().resume()
        verifySessionKept()
        controller.pause().stop().destroy()
    }

    @Test fun `recreating the main activity leaves the existing session alone`() {
        val state = Bundle()
        activity().create().start().resume().pause().stop().saveInstanceState(state).destroy()
        val recreated = activity().create(state).start().resume()
        verifySessionKept()
        recreated.pause().stop().destroy()
    }

    @Test fun `denied capture clears the pending scene before an Activity can be restored`() {
        val controller = activity().create().start().resume()
        val activity = controller.get()
        val pending = ScenarioActivity::class.java.getDeclaredField("requestedScenarioId").apply { isAccessible = true }
        val opening = ScenarioActivity::class.java.getDeclaredField("openingScenario").apply { isAccessible = true }
        pending.set(activity, 123L)
        opening.set(activity, true)
        ScenarioActivity::class.java.getDeclaredMethod("showProjectionDeniedToast").apply { isAccessible = true }.invoke(activity)
        org.junit.Assert.assertNull(pending.get(activity))
        org.junit.Assert.assertEquals(false, opening.get(activity))
        val saved = Bundle()
        controller.pause().stop().saveInstanceState(saved).destroy()
        org.junit.Assert.assertFalse(saved.containsKey("requestedScenario"))
    }

    private fun activity() = Robolectric.buildActivity(ScenarioActivity::class.java).also { controller ->
        com.xm.zidonghua.recovery.StartupReadiness.ready.value = true
        val activity = controller.get()
        activity.setTheme(R.style.AppTheme)
        // Supply the real ViewModel with a connected session, bypassing only generated Hilt plumbing.
        val hilt = requireNotNull(ScenarioActivity::class.java.superclass)
        hilt.getDeclaredField("injected").apply { isAccessible = true }.set(activity, true)
        hilt.getDeclaredField("componentManager").apply { isAccessible = true }
            .set(activity, mockk<ActivityComponentManager>(relaxed = true))
        ScenarioActivity::class.java.getDeclaredField("scenarioViewModel\$delegate")
            .apply { isAccessible = true }.set(activity, lazy { model })
        // List rendering has its own tests; keep the actual activity lifecycle under test here.
        activity.supportFragmentManager.fragmentFactory = object : FragmentFactory() {
            override fun instantiate(classLoader: ClassLoader, className: String): Fragment = Fragment()
        }
    }

    private fun verifySessionKept() {
        verify(exactly = 0) { service.stopScenario() }
        coVerify(exactly = 0) { service.stopScenarioAndAwait() }
        verify(exactly = 0) { service.release() }
    }
}
