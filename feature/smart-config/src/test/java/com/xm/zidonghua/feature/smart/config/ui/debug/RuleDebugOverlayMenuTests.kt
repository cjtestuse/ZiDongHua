package com.xm.zidonghua.feature.smart.config.ui.debug

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Point
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.di.OverlaysEntryPoint
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.common.overlays.menu.implementation.common.OverlayMenuPositionDataSource
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.display.di.DisplayEntryPoint
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.domain.RuleDebugPhase
import com.xm.zidonghua.core.processing.domain.RuleDebugState
import com.xm.zidonghua.core.processing.domain.RuleDebugMode
import com.xm.zidonghua.core.processing.domain.RuleDebugSkipReason
import com.xm.zidonghua.core.processing.domain.RuleDebugActionResult
import com.xm.zidonghua.core.processing.domain.RuleDebugResult
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.counter.ComparisonOperation
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.processing.domain.model.ConditionEvaluationDetails
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import android.graphics.Rect
import android.widget.TextView
import org.robolectric.shadows.ShadowDialog
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.OverlayRuleDebugBinding
import dagger.hilt.EntryPoints
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class RuleDebugOverlayMenuTests {
    private val dispatcher = StandardTestDispatcher()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val windows = mockk<WindowManager>(relaxed = true)
    private var usePlatformWindowManager = false
    private val overlays = mockk<OverlayManager>(relaxed = true)
    private val positions = mockk<OverlayMenuPositionDataSource>(relaxed = true)
    private val display = mockk<DisplayConfigManager> {
        every { displayConfig } returns DisplayConfig(Point(360, 720), Configuration.ORIENTATION_PORTRAIT, 0, emptyMap())
    }
    private val id = Identifier(databaseId = 1)
    private val pause = Pause(id, id, "Wait", 0, 5000)
    private val event = RuleEvent(id, id, "Rule", AND, listOf(pause))
    private val state = MutableStateFlow(RuleDebugState(event, RuleDebugPhase.ACTIONS, initialized = true))
    private val model = mockk<RuleDebugViewModel>(relaxed = true)
    private lateinit var menu: RuleDebugOverlayMenu
    private lateinit var binding: OverlayRuleDebugBinding

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        mockkStatic(EntryPoints::class)
        every { EntryPoints.get(any(), DisplayEntryPoint::class.java) } returns
            mockk { every { displayMetrics() } returns display }
        every { EntryPoints.get(any(), OverlaysEntryPoint::class.java) } returns mockk {
            every { overlayMenuPositionDataSource() } returns positions
            every { overlayManager() } returns overlays
        }
        every { positions.loadMenuPosition(any()) } returns null
        every { model.state } returns state
        every { model.sceneNamesForDisplay } returns kotlinx.coroutines.flow.flowOf(emptyMap())
        val context = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.WINDOW_SERVICE && !usePlatformWindowManager) windows else super.getSystemService(name)
        }
        menu = RuleDebugOverlayMenu()
        menu.javaClass.getDeclaredField("viewModel\$delegate").apply { isAccessible = true }.set(menu, lazy { model })
        menu.javaClass.methods.single { it.name.startsWith("create\$") && it.parameterCount == 2 }.invoke(menu, context, null)
        binding = menu.javaClass.getDeclaredField("binding").apply { isAccessible = true }.get(menu) as OverlayRuleDebugBinding
        menu.show()
        render(state.value)
    }

    @After fun teardown() {
        menu.finish()
        dispatcher.scheduler.advanceUntilIdle()
        unmockkStatic(EntryPoints::class)
        Dispatchers.resetMain()
    }

    private fun render(value: RuleDebugState) {
        state.value = value
        dispatcher.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun `an unconfirmed launch shows its diagnostic notice rather than an unconditional completed label`() {
        render(state.value.copy(phase = RuleDebugPhase.COMPLETED, actionIndex = 1,
            history = listOf(RuleDebugActionResult(pause, 1,
                launchNotice = com.xm.zidonghua.core.common.actions.ActivityLaunchStatus.PENDING))))
        assertEquals(menu.context.getString(R.string.launch_diagnostic_dispatched_status), binding.layoutStepPreview.textStatus.text)
        assertEquals(View.VISIBLE, binding.layoutStepPreview.textStepError.visibility)
        assertTrue(binding.layoutStepPreview.textStepError.text.contains(menu.context.getString(R.string.launch_diagnostic_pending_notice)))
    }

    private fun assertVisible(touchable: Boolean) {
        assertEquals(View.VISIBLE, binding.root.visibility)
        assertEquals(View.VISIBLE, binding.menuBackground.visibility)
        assertEquals(View.VISIBLE, binding.layoutStepPreview.root.visibility)
        val flags = (OverlayMenu::class.java.getDeclaredField("menuLayoutParams").apply { isAccessible = true }
            .get(menu) as WindowManager.LayoutParams).flags
        assertEquals(touchable, flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0)
    }

    @Test fun `sequence shows rule progress and distinct next-rule and next-round controls`() {
        render(state.value.copy(mode = RuleDebugMode.SEQUENCE, ruleIndex = 1, ruleCount = 3))
        assertTrue(binding.layoutStepPreview.textStepName.text.contains("2/3"))
        assertTrue(binding.layoutStepPreview.textStepDetail.text.contains("Wait"))
        render(state.value.copy(phase = RuleDebugPhase.NEXT_RULE, skipReason = RuleDebugSkipReason.COOLDOWN))
        assertEquals(menu.context.getString(R.string.rule_debug_next_rule), binding.layoutStepPreview.btnStepAction.text)
        assertEquals(menu.context.getString(R.string.rule_debug_skip_cooldown), binding.layoutStepPreview.textStatus.text)
        assertFalse(binding.layoutStepPreview.btnStepEdit.isEnabled)
        assertTrue(binding.layoutStepPreview.btnStepAction.isEnabled)
        assertVisible(true)
        render(state.value.copy(ruleIndex = 2, skipReason = null))
        assertEquals(menu.context.getString(R.string.rule_debug_finish_round), binding.layoutStepPreview.btnStepAction.text)
        render(state.value.copy(phase = RuleDebugPhase.ROUND_COMPLETED))
        assertEquals(menu.context.getString(R.string.rule_debug_next_round), binding.layoutStepPreview.btnStepAction.text)
        assertTrue(binding.layoutStepPreview.btnStepAction.isEnabled)
        render(state.value.copy(phase = RuleDebugPhase.COMPLETED))
        assertEquals(menu.context.getString(R.string.rule_debug_all_completed), binding.layoutStepPreview.textStatus.text)
        assertFalse(binding.layoutStepPreview.btnStepAction.isEnabled)
        assertTrue(binding.layoutStepPreview.btnStepMore.isEnabled)
    }

    @Test fun `waiting executing retry and completion keep the panel visible with correct controls`() {
        assertVisible(true)
        assertTrue(binding.layoutStepPreview.btnStepEdit.isEnabled)
        render(state.value.copy(busy = true))
        assertVisible(true) // A long wait must retain its Stop and Move controls.
        with(binding.layoutStepPreview) {
            assertEquals(menu.context.getString(R.string.step_debug_running), btnStepAction.text)
            listOf(btnStepAction, btnStepEdit, btnStepInsertBefore, btnStepInsertAfter, btnStepMore)
                .forEach { assertFalse(it.isEnabled) }
        }
        render(state.value.copy(busy = false, error = "Failed"))
        assertVisible(true)
        assertEquals(menu.context.getString(R.string.step_debug_retry), binding.layoutStepPreview.btnStepAction.text)
        assertTrue(binding.layoutStepPreview.btnStepMore.isEnabled)
        render(state.value.copy(phase = RuleDebugPhase.COMPLETED, error = null))
        assertVisible(true)
        assertFalse(binding.layoutStepPreview.btnStepAction.isEnabled)
        assertTrue(binding.layoutStepPreview.btnStepMore.isEnabled)
    }

    @Test fun `all completed boundaries retain the executed step and three edit controls`() {
        for (phase in listOf(RuleDebugPhase.NEXT_RULE, RuleDebugPhase.ROUND_COMPLETED, RuleDebugPhase.COMPLETED)) {
            render(state.value.copy(phase = phase, actionIndex = 1, history = listOf(RuleDebugActionResult(pause, 1))))
            assertVisible(true)
            with(binding.layoutStepPreview) {
                assertTrue(textStepName.text.contains("Wait")); assertTrue(textStepDetail.text.contains("Wait"))
                assertTrue(btnStepEdit.isEnabled); assertTrue(btnStepInsertBefore.isEnabled); assertTrue(btnStepInsertAfter.isEnabled)
            }
        }
        render(state.value.copy(busy = true))
        assertFalse(binding.layoutStepPreview.btnStepEdit.isEnabled)
        render(state.value.copy(busy = false, phase = RuleDebugPhase.STOPPED))
        assertFalse(binding.layoutStepPreview.btnStepEdit.isEnabled)
    }

    @Test fun `an injected click passes through without hiding and restores input after failure`() {
        val click = Click(id, id, "Click", 0, 100, Click.PositionType.USER_SELECTED, Point(20, 40))
        render(state.value.copy(event = event.copy(actions = listOf(click)), busy = true))
        assertVisible(false)
        render(state.value.copy(busy = false, error = "Injection rejected"))
        assertVisible(true)
        assertTrue(binding.layoutStepPreview.btnStepAction.isEnabled)
        render(state.value.copy(phase = RuleDebugPhase.CONDITIONS, busy = true, error = null))
        assertVisible(true) // Condition checks do not inject touches.
    }

    @Test fun `stop cancels a long wait on touch down without waiting for touch up`() {
        render(state.value.copy(busy = true))
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 12f, 12f, 0)
        try { assertTrue(binding.btnStop.dispatchTouchEvent(down)) } finally { down.recycle() }
        verifyOrder { model.interruptStep(); model.stop() }
    }

    @Test fun `an unmet number displays its reason and a direct details entry without executing actions`() {
        val number = ScreenCondition.Number(id, id, "Number", 80, priority = 0,
            detectionArea = Rect(0, 0, 100, 100), comparisonOperation = ComparisonOperation.EQUALS,
            counterValue = CounterOperationValue.Number(8.0))
        val result = ProcessedConditionResult.Screen(false, true, number, 97.5, null, null,
            ConditionEvaluationDetails(actualValue = 18.0, expectedValue = 8.0))
        render(state.value.copy(phase = RuleDebugPhase.CONDITIONS, conditionsFulfilled = false,
            conditions = listOf(result), mode = RuleDebugMode.SEQUENCE))
        with(binding.layoutStepPreview.textStepError) {
            assertEquals(View.VISIBLE, visibility)
            assertTrue(text.contains("Number")); assertTrue(text.contains("18")); assertTrue(text.contains("8"))
            assertTrue(isClickable)
        }
        render(state.value.copy(results = listOf(RuleDebugResult(event.copy(id = Identifier(databaseId = 99),
            name = "EarlierRule"), listOf(result), false, null, emptyList()))))
        // Dialog construction requires Android's real WindowManagerImpl; the menu uses a mock for flag assertions.
        usePlatformWindowManager = true
        try {
            binding.layoutStepPreview.textStepError.performClick()
            val dialog = checkNotNull(ShadowDialog.getLatestDialog())
            val message = dialog.findViewById<TextView>(android.R.id.message).text.toString()
            assertTrue(message.contains("Number")); assertTrue(message.contains("18"))
            assertFalse(message.contains("EarlierRule"))
            dialog.dismiss()
        } finally { usePlatformWindowManager = false }
        verify(exactly = 0) { model.next() }
        render(state.value.copy(busy = true))
        assertEquals(View.GONE, binding.layoutStepPreview.textStepError.visibility)
    }

    @Test fun `ordinary debug help includes all panel controls without running any step`() {
        usePlatformWindowManager = true
        try {
            binding.root.findViewById<View>(com.xm.zidonghua.core.common.overlays.R.id.btn_menu_help).performClick()
            dispatcher.scheduler.runCurrent()
            val dialog = ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            fun texts(view: View): List<String> = buildList {
                if (view is TextView && view.visibility == View.VISIBLE) add(view.text.toString())
                if (view is android.view.ViewGroup) repeat(view.childCount) { addAll(texts(view.getChildAt(it))) }
            }
            val text = texts(dialog.window!!.decorView)
            for (control in listOf(binding.layoutStepPreview.btnStepEdit, binding.layoutStepPreview.btnStepInsertBefore,
                binding.layoutStepPreview.btnStepInsertAfter, binding.layoutStepPreview.btnStepAction))
                assertTrue(text.contains(control.text.toString()))
            dialog.dismiss()
            verify(exactly = 0) { model.next() }
            verify(exactly = 0) { model.beginEdit(any()) }
        } finally { usePlatformWindowManager = false }
    }
    @Test fun `visual condition checks temporarily collapse the panel while stop remains available`() {
        val image = ScreenCondition.Image(id, id, "Image", 0, true, 5, "ref.png", Rect(10,20,40,60), 1, null)
        val visual = state.value.copy(event = event.copy(conditions = listOf(image)), phase = RuleDebugPhase.CONDITIONS, busy = true)
        render(visual)
        assertEquals(View.GONE, binding.layoutStepPreview.root.visibility)
        assertEquals(View.VISIBLE, binding.btnStop.visibility)
        assertTrue(binding.btnStop.isEnabled)
        render(visual.copy(busy = false))
        assertEquals(View.VISIBLE, binding.layoutStepPreview.root.visibility)
    }

}
