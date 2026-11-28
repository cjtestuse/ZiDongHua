package com.xm.zidonghua.feature.smart.config.ui.scenario

import android.app.Application
import android.content.res.Configuration
import android.graphics.Point
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.common.overlays.di.OverlaysEntryPoint
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.display.di.DisplayEntryPoint
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.RuleListViewModel
import dagger.hilt.EntryPoints
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ScenarioSaveInteractionTests {
    private val dispatcher = StandardTestDispatcher()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val overlays = mockk<OverlayManager>(relaxed = true)
    private val model = mockk<ScenarioDialogViewModel>(relaxed = true)
    private lateinit var dialog: ScenarioDialog
    @Before fun setup() {
        Dispatchers.setMain(dispatcher); mockkStatic(EntryPoints::class)
        val display = mockk<DisplayConfigManager> { every { displayConfig } returns DisplayConfig(Point(360,720), Configuration.ORIENTATION_PORTRAIT, 0, emptyMap()) }
        every { EntryPoints.get(any(),DisplayEntryPoint::class.java) } returns mockk { every { displayMetrics() } returns display }
        every { EntryPoints.get(any(),OverlaysEntryPoint::class.java) } returns mockk { every { overlayManager() } returns overlays }
        every { overlays.navigateUp(any()) } returns true
        every { model.initialScenarioName } returns "QA"
        every { model.scenarioName } returns flowOf("QA")
        every { model.editedScenarioHasChanged } returns kotlinx.coroutines.flow.MutableStateFlow(false)
        every { model.isEditingScenario } returns flowOf(true)
        every { model.navItemsValidity } returns flowOf(emptyMap())
        every { model.scenarioCanBeSaved } returns flowOf(true)
        val component = mockk<com.xm.zidonghua.core.common.overlays.di.OverlayComponent>()
        val builder = mockk<com.xm.zidonghua.core.common.overlays.di.OverlayComponentBuilder>()
        every { builder.overlay(any()) } returns builder
        every { builder.build() } returns component
        @Suppress("UNCHECKED_CAST")
        val entryClass = Class.forName("com.xm.zidonghua.core.common.overlays.di.OverlayComponentBuilderEntryPoint") as Class<Any>
        val entry = java.lang.reflect.Proxy.newProxyInstance(entryClass.classLoader, arrayOf(entryClass)) { _, method, _ ->
            if (method.name == "overlayComponentBuilder") builder else null
        }
        every { EntryPoints.get(any(), entryClass) } returns entry
        val list = mockk<RuleListViewModel>(relaxed = true) {
            every { eventsItems } returns flowOf(emptyList())
            every { counterCount } returns flowOf(0)
            every { copyButtonIsVisible } returns flowOf(false)
        }
        every { EntryPoints.get(any(),ScenarioConfigViewModelsEntryPoint::class.java) } returns mockk {
            every { scenarioDialogViewModel() } returns model
            every { imageEventListViewModel() } returns list
        }
    }
    @After fun cleanup() {
        if (this::dialog.isInitialized) dialog.finish()
        dispatcher.scheduler.runCurrent(); unmockkStatic(EntryPoints::class); Dispatchers.resetMain()
    }
    private fun drain() { dispatcher.scheduler.runCurrent(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)); dispatcher.scheduler.runCurrent() }
    private fun open(save: suspend () -> Boolean = { false }) {
        dialog = ScenarioDialog(onConfigSaved = save, onConfigDiscarded = {})
        com.xm.zidonghua.core.common.overlays.base.BaseOverlay::class.java.getDeclaredField("hiltComponent\$delegate").apply { isAccessible = true }.set(dialog, lazy { mockk<com.xm.zidonghua.core.common.overlays.di.OverlayComponent>() })
        dialog.javaClass.methods.single { it.name.startsWith("create$") && it.parameterCount == 2 }.invoke(dialog, app, null)
        dialog.show(); drain()
    }
    @Test fun `failed save keeps the existing editor open`() {
        open(); dialog.topBarBinding.buttonSave.performClick(); drain()
        verify(exactly = 0) { overlays.navigateUp(any()) }
    }
    @Test fun `storage exception preserves editing and allows retry`() {
        var attempt = 0
        open { attempt++; if (attempt == 1) throw IllegalStateException("Test storage failure") else true }
        dialog.topBarBinding.buttonSave.performClick(); drain()
        verify(exactly = 0) { overlays.navigateUp(any()) }
        Assert.assertTrue(dialog.topBarBinding.buttonSave.isEnabled)
        Assert.assertEquals(android.view.View.VISIBLE, dialog.topBarBinding.buttonDelete.visibility)
        Assert.assertFalse(dialog.topBarBinding.buttonDelete.isEnabled)
        Assert.assertEquals(android.view.View.VISIBLE, dialog.topBarBinding.buttonCopy.visibility)
        Assert.assertFalse(dialog.topBarBinding.buttonCopy.isEnabled)
        Assert.assertTrue(dialog.listActions.createButton.isEnabled)
        dispatcher.scheduler.advanceTimeBy(600); drain()
        dialog.topBarBinding.buttonSave.performClick(); drain()
        Assert.assertEquals(2, attempt)
        verify(exactly = 1) { overlays.navigateUp(any()) }
    }
    @Test fun `pending save blocks repeat save and back until persistence completes`() {
        val result = kotlinx.coroutines.CompletableDeferred<Boolean>(); var calls = 0
        open { calls++; result.await() }
        dialog.topBarBinding.buttonSave.performClick(); drain()
        dialog.topBarBinding.buttonSave.performClick(); dialog.back(); drain()
        Assert.assertEquals(1, calls)
        Assert.assertFalse(dialog.topBarBinding.buttonSave.isEnabled)
        Assert.assertFalse(dialog.listActions.createButton.isEnabled)
        verify(exactly = 0) { overlays.navigateUp(any()) }
        result.complete(true); drain()
        verify(exactly = 1) { overlays.navigateUp(any()) }
    }

}
