package com.xm.zidonghua.feature.smart.config.ui.mainmenu

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Point
import android.os.Looper
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.common.overlays.di.OverlaysEntryPoint
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.common.overlays.menu.implementation.common.OverlayMenuPositionDataSource
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.display.di.DisplayEntryPoint
import com.xm.zidonghua.feature.smart.config.databinding.OverlayMenuBinding
import com.xm.zidonghua.feature.smart.config.R
import dagger.hilt.EntryPoints
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class MainMenuAvailabilityTests {
    private val dispatcher = StandardTestDispatcher()
    private val available = MutableStateFlow(true)
    private val captureSatisfied = MutableStateFlow(true)
    private val detection = MutableStateFlow<UiState>(UiState.Idle)
    private var usePlatformWindows = false
    private var menuParams: WindowManager.LayoutParams? = null
    private val model = mockk<MainMenuModel>(relaxed = true)
    private lateinit var menu: MainMenu
    private lateinit var binding: OverlayMenuBinding

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val windows = mockk<WindowManager>(relaxed = true)
        every { windows.addView(any(), any()) } answers {
            menuParams = WindowManager.LayoutParams().apply { copyFrom(secondArg()) }
        }
        val positions = mockk<OverlayMenuPositionDataSource>(relaxed = true) {
            every { loadMenuPosition(any()) } returns null
        }
        val display = mockk<DisplayConfigManager> {
            every { displayConfig } returns DisplayConfig(Point(360, 720), Configuration.ORIENTATION_PORTRAIT, 0, emptyMap())
        }
        mockkStatic(EntryPoints::class)
        every { EntryPoints.get(any(), DisplayEntryPoint::class.java) } returns
            mockk { every { displayMetrics() } returns display }
        every { EntryPoints.get(any(), OverlaysEntryPoint::class.java) } returns mockk {
            every { overlayMenuPositionDataSource() } returns positions
            every { overlayManager() } returns mockk<OverlayManager>(relaxed = true)
        }
        every { model.isStartButtonEnabled } returns available
        every { model.captureRequirementSatisfied } returns captureSatisfied
        every { model.detectionState } returns detection
        every { model.nativeLibError } returns flowOf(false)
        every { model.screenCaptureError } returns flowOf(false)
        every { model.executionError } returns flowOf(null)
        val context = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.WINDOW_SERVICE && !usePlatformWindows) windows else super.getSystemService(name)
        }
        menu = MainMenu(onStopClicked = {})
        menu.javaClass.getDeclaredField("viewModel\$delegate").apply { isAccessible = true }.set(menu, lazy { model })
        menu.javaClass.methods.single { it.name.startsWith("create\$") && it.parameterCount == 2 }.invoke(menu, context, null)
        binding = menu.javaClass.getDeclaredField("viewBinding").apply { isAccessible = true }.get(menu) as OverlayMenuBinding
        menu.show()
        drain()
    }

    @After fun teardown() {
        menu.finish()
        drain()
        unmockkStatic(EntryPoints::class)
        Dispatchers.resetMain()
    }

    private fun drain() {
        dispatcher.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        dispatcher.scheduler.runCurrent()
    }

    private fun compactRoot(): android.view.ViewGroup =
        com.xm.zidonghua.core.common.overlays.menu.OverlayMenu::class.java.getDeclaredField("compactLayout")
            .apply {isAccessible=true}.get(menu) as android.view.ViewGroup

    private fun assertCompacted(compacted: Boolean) {
        assertEquals(if(compacted) android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,binding.root.importantForAccessibility)
        assertEquals(if(compacted) android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,compactRoot().importantForAccessibility)
    }

    private fun assertAvailability(enabled: Boolean) {
        listOf(binding.btnPlay, binding.btnRuleDebug).forEach {
            assertEquals(enabled, it.isEnabled)
            if (enabled) assertEquals(1f, it.alpha, 0f)
            else assertTrue(it.alpha < 1f)
        }
    }

    @Test @Config(sdk = [35]) fun `static execution controls do not request display touch boost`() {
        assertFalse(checkNotNull(menuParams).frameRateBoostOnTouchEnabled)
    }

    @Test fun `returning from debug paints enabled controls before the show animation resumes input`() {
        available.value = false // Preparing an editable debug session disables starting another run.
        drain()
        assertAvailability(false)
        menu.hide()
        drain()
        available.value = true // Debug cleanup finishes while the root menu is hidden.
        drain()
        assertAvailability(true)
        menu.show()
        assertAvailability(true) // No disabled first frame while waiting for RESUMED.
    }

    @Test fun `genuine unavailable state is applied while hidden and stays disabled on return`() {
        assertAvailability(true)
        menu.hide()
        drain()
        available.value = false
        drain()
        assertAvailability(false)
        menu.show()
        assertAvailability(false)
    }

    @Test fun `preparing immediately uses the compact cancellable menu and running does not reexpand it`() {
        binding.btnPlay.performClick()
        dispatcher.scheduler.runCurrent()
        verify(exactly = 1) { model.toggleDetection(any()) }
        detection.value = UiState.Starting
        dispatcher.scheduler.runCurrent()
        assertCompacted(true)
        val pause=compactRoot().findViewById<android.view.View>(R.id.btn_play)
        assertEquals(android.view.View.VISIBLE,pause.visibility)
        assertTrue(pause.isEnabled)
        // Pausing a pending run must not open a model/projection setup page.
        every { model.shouldDownloadModels() } returns true
        every { model.shouldRestartMediaProjection() } returns true
        pause.performClick()
        dispatcher.scheduler.runCurrent()
        // No virtual time has advanced: pause must work inside the normal 500ms menu debounce.
        verify(exactly = 2) { model.toggleDetection(any()) }
        detection.value = UiState.Detecting
        dispatcher.scheduler.runCurrent()
        assertCompacted(true)
        detection.value = UiState.Idle
        dispatcher.scheduler.runCurrent()
        assertCompacted(false)
    }

    private fun helpText(): Pair<androidx.appcompat.app.AlertDialog, List<String>> {
        usePlatformWindows = true
        try {
            binding.root.findViewById<android.view.View>(com.xm.zidonghua.core.common.overlays.R.id.btn_menu_help).performClick()
            dispatcher.scheduler.runCurrent()
        } finally { usePlatformWindows = false }
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        fun texts(view: android.view.View): List<String> = buildList {
            if (view is android.widget.TextView && view.visibility == android.view.View.VISIBLE) add(view.text.toString())
            if (view is android.view.ViewGroup) repeat(view.childCount) { addAll(texts(view.getChildAt(it))) }
        }
        return dialog to texts(dialog.window!!.decorView)
    }

    @Test fun `ordinary help is available before and after execution without invoking actions`() {
        val help = com.xm.zidonghua.core.common.overlays.R.string.menu_help_config_name
        val (idleDialog, idleText) = helpText()
        assertTrue(idleText.contains(menu.context.getString(help)))
        idleDialog.dismiss()
        dispatcher.scheduler.advanceTimeBy(600)
        drain()
        detection.value = UiState.Detecting
        drain()
        assertCompacted(true)
        assertNull(compactRoot().findViewById<android.view.View>(com.xm.zidonghua.core.common.overlays.R.id.btn_menu_help))
        detection.value = UiState.Idle
        drain()
        val (restoredDialog, restoredText) = helpText()
        assertTrue(restoredText.contains(menu.context.getString(help)))
        restoredDialog.dismiss()
        verify(exactly = 0) { model.toggleDetection(any()) }
        verify(exactly = 0) { model.startScenarioEdition(any(), any()) }
    }
    @Test fun `idle shows all actions and execution automatically keeps only pause and move`() {
        fun visibleIds():List<Int> {
            val items=if(binding.root.importantForAccessibility==android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
                compactRoot().findViewById<android.view.ViewGroup>(R.id.menu_items) else binding.menuItems
            return (0 until items.childCount).map { items.getChildAt(it) }
            .filter { it.visibility == android.view.View.VISIBLE }.map { it.id }
        }
        val idleIds = listOf(R.id.btn_play, R.id.btn_rule_debug, R.id.btn_stop, R.id.btn_click_list,
            com.xm.zidonghua.core.common.overlays.R.id.btn_menu_help, R.id.btn_move)
        assertEquals(idleIds, visibleIds())
        repeat(2) {
            detection.value = UiState.Detecting; drain()
            assertEquals(listOf(R.id.btn_play, R.id.btn_move), visibleIds())
            detection.value = UiState.Idle; drain()
            assertEquals(idleIds, visibleIds())
        }
        menu.hide(); drain(); menu.show(); drain()
        assertEquals(idleIds, visibleIds())
    }
}
