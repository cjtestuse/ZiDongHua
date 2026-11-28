/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.feature.smart.config.ui.mainmenu

import com.xm.zidonghua.core.base.diagnostics.DiagnosticOutcome

import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric
import com.xm.zidonghua.core.base.diagnostics.DiagnosticOperation
import com.xm.zidonghua.core.base.diagnostics.traceSync
import com.xm.zidonghua.core.base.diagnostics.codeOwner

import com.xm.zidonghua.core.common.overlays.menu.MenuItemHelp
import com.xm.zidonghua.core.common.overlays.R as HelpR
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.View

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.base.isStopScenarioKey
import com.xm.zidonghua.feature.help.TipsNavigator
import com.xm.zidonghua.feature.help.getTipsNavigator
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.feature.help.Tip
import com.xm.zidonghua.core.ui.utils.getAppThemeContext
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.OverlayMenuBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.starters.newRestartMediaProjectionStarterOverlay
import com.xm.zidonghua.feature.smart.config.ui.common.starters.withScreenCapture
import com.xm.zidonghua.feature.smart.config.ui.debug.RuleDebugOverlayMenu
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.alphabet.AlphabetActivity
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.alphabet.required.RequiredAlphabetFragment
import com.xm.zidonghua.feature.smart.config.ui.scenario.ScenarioDialog

import com.google.android.material.dialog.MaterialAlertDialogBuilder

import kotlinx.coroutines.launch

/**
 * [OverlayMenu] implementation for displaying the main menu overlay.
 *
 * This is the menu displayed once the service is started via the [com.xm.zidonghua.scenarios.ScenarioActivity]
 * once the user has selected a scenario to be used. It allows the user to start the detection on the currently loaded
 * scenario, as well as editing the attached list of events.
 *
 * There is no overlay views attached to this overlay menu, meaning that the user will always be able to clicks on the
 * Activities displayed below it.
 */
class MainMenu(private var openConfigurationOnStart: Boolean = false, private val onStopClicked: () -> Unit) : OverlayMenu() {

    /** The view model for this menu. */
    private val viewModel: MainMenuModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { mainMenuViewModel() },
    )

    private val tipsNavigator: TipsNavigator by lazy {
        context.getTipsNavigator()
    }


    /** View binding for the content of the overlay. */
    private lateinit var viewBinding: OverlayMenuBinding
    private lateinit var playIcon: android.graphics.drawable.Drawable
    private lateinit var pauseIcon: android.graphics.drawable.Drawable
    /**
     * Tells if this service has handled onKeyEvent with ACTION_DOWN for a key in order to return
     * the correct value when ACTION_UP is received.
     */
    private var keyDownHandled: Boolean = false
    private var openingRuleDebug = false
    private var openingConfiguration = false
    private var runningControlsReady = false

    override val boostMenuFrameRateOnTouch: Boolean get() = false

    override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup {
        viewBinding = OverlayMenuBinding.inflate(layoutInflater)
        playIcon = checkNotNull(viewBinding.btnPlay.drawable)
        pauseIcon = checkNotNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_pause))

        return viewBinding.root
    }

    override fun onCreate() {
        super.onCreate()
        // Starting and stopping are guarded by the execution state/mutex. The shared 500ms
        // menu debounce would otherwise discard an immediate pause after pressing start.
        viewBinding.btnPlay.setOnClickListener(::onPlayPauseMenuClicked)
        observeMenuTouch(viewBinding.btnPlay)
        val running = com.xm.zidonghua.feature.smart.config.databinding.OverlayRunningControlsBinding.inflate(
            LayoutInflater.from(context))
        running.btnPlay.setOnClickListener(::onPlayPauseMenuClicked)
        observeMenuTouch(running.btnPlay)
        runningControlsReady = prepareCompactMenu(running.root, running.btnMove)
        viewModel.setStartPresentation(this) {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) true
            else if (!runningControlsReady) false
            else {
                updateDetectionState(UiState.Starting)
                awaitMenuPresentation()
            }
        }

        setOverlayViewVisibility(false)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                // Keep the hidden menu ready for its first frame when returning from a child.
                // RESUMED is delayed until the fade-in ends; waiting for it flashes stale disabled controls.
                launch { viewModel.isStartButtonEnabled.collect(::updatePlayPauseButtonEnabledState) }
                launch { viewModel.captureRequirementSatisfied.collect(::updateProjectionErrorBadge) }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch { viewModel.detectionState.collect(::updateDetectionState) }
                launch { viewModel.nativeLibError.collect(::showNativeLibErrorDialogIfNeeded) }
                launch { viewModel.screenCaptureError.collect(::showScreenCaptureErrorDialogIfNeeded) }
                launch { viewModel.executionError.collect(::showExecutionErrorDialogIfNeeded) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // A debug child uses the same processor; paint the root's current state before showing it.
        updateDetectionState(viewModel.detectionState.value)

        if (openConfigurationOnStart) {
            openConfigurationOnStart = false
            onConfigureClicked()
        }
    }

    override fun onStop() {
        super.onStop()
        viewBinding.btnPlay.tag = null
    }

    override fun onDestroy() {
        viewModel.setStartPresentation(this, null)
        viewModel.cancelScenarioChanges()
        super.onDestroy()
    }

    override fun onKeyEvent(keyEvent: KeyEvent): Boolean {
        if (!keyEvent.isStopScenarioKey()) return false

        when (keyEvent.action) {
            KeyEvent.ACTION_DOWN -> {
                if (viewModel.stopDetection()) {
                    keyDownHandled = true
                    return true
                }
            }

            KeyEvent.ACTION_UP -> {
                if (keyDownHandled) {
                    keyDownHandled = false
                    return true
                }
            }
        }

        return false
    }

    override fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
        R.id.btn_play -> if (viewModel.detectionState.value != UiState.Idle)
            menuHelp(view, HelpR.string.menu_help_pause, HelpR.string.menu_help_pause_name)
        else menuHelp(view, HelpR.string.menu_help_start, HelpR.string.menu_help_start_name)
        R.id.btn_rule_debug -> menuHelp(view, HelpR.string.menu_help_debug)
        R.id.btn_stop -> menuHelp(view, HelpR.string.menu_help_close, HelpR.string.menu_help_close_name)
        R.id.btn_click_list -> menuHelp(view, HelpR.string.menu_help_config, HelpR.string.menu_help_config_name)
        else -> super.menuItemHelp(view)
    }

    override fun onMenuItemClicked(viewId: Int) {
        when (viewId) {
            R.id.btn_play -> onPlayPauseClicked()
            R.id.btn_rule_debug -> onRuleDebugClicked()
            R.id.btn_click_list -> onConfigureClicked()
            R.id.btn_stop -> onStopClicked()
        }
    }

    fun onMediaProjectionLost() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return

        overlayManager.navigateUpToRoot(context)
        viewModel.cancelScenarioChanges()
    }

    private fun onConfigureClicked() {
        if (openingConfiguration || openingRuleDebug) return
        openingConfiguration = true
        viewModel.startScenarioEdition(onFailure = { openingConfiguration = false }) {
            openingConfiguration = false
            if (overlayManager.getBackStackTop() === this && lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED))
                showScenarioConfigDialog()
            else viewModel.cancelScenarioChanges()
        }
    }

    private fun onRuleDebugClicked() {
        if (openingRuleDebug || openingConfiguration || viewModel.detectionState.value != UiState.Idle) return
        openingRuleDebug = true
        viewModel.startScenarioEdition(onFailure = { openingRuleDebug = false }) {
            if (overlayManager.getBackStackTop() !== this || !lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                openingRuleDebug = false
                viewModel.cancelScenarioChanges()
                return@startScenarioEdition
            }
            val rules = viewModel.getDebugRules()
            fun open() {
                withScreenCapture(onCancelled = {
                    openingRuleDebug = false
                    viewModel.cancelScenarioChanges()
                }) {
                    openingRuleDebug = false
                    overlayManager.navigateTo(context, RuleDebugOverlayMenu(), hideCurrent = true)
                }
            }
            when (rules.size) {
                0 -> {
                    openingRuleDebug = false
                    viewModel.cancelScenarioChanges()
                    android.widget.Toast.makeText(context, R.string.rule_debug_empty, android.widget.Toast.LENGTH_LONG).show()
                }
                else -> open()
            }
        }
    }

    private fun onPlayPauseMenuClicked(view: View) {
        DiagnosticLog.traceSync(DiagnosticOperation.UI_ACTION, mapOf(
            DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
            DiagnosticMetric.INDEX to view.id.toLong(),
        ), sampled = false) { span ->
            if (lifecycle.currentState != Lifecycle.State.RESUMED) {
                span.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.BUSY,
                    metrics = mapOf(DiagnosticMetric.PHASE to lifecycle.currentState.ordinal.toLong()))
            } else onPlayPauseClicked()
        }
    }

    private fun onPlayPauseClicked() {
        if (openingRuleDebug || openingConfiguration) return
        if (viewModel.detectionState.value != UiState.Idle) {
            viewModel.toggleDetection(context)
            return
        }
        if (viewModel.shouldDownloadModels()) {
            context.startActivity(AlphabetActivity.getStartIntent(context, RequiredAlphabetFragment.FRAGMENT_TAG))
            return
        }

        if (viewModel.shouldRestartMediaProjection()) {
            showRestartMediaProjectionScreen()
            return
        }

        if (viewModel.shouldShowStopVolumeDownTipDialog()) {
            showStopVolumeDownTipDialog()
            return
        }

        viewModel.toggleDetection(context)
    }

    /** Refresh the play menu item according to the scenario state. */
    private fun updatePlayPauseButtonEnabledState(canStartDetection: Boolean) {
        setMenuItemViewEnabled(viewBinding.btnPlay, canStartDetection)
        setMenuItemViewEnabled(viewBinding.btnRuleDebug, canStartDetection)
    }

    /** Refresh the menu layout according to the detection state. */
    private fun updateDetectionState(newState: UiState) {
        val currentState = viewBinding.btnPlay.tag
        if (currentState == newState) return

        viewBinding.btnPlay.tag = newState
        val idle = newState == UiState.Idle
        val preparedControls = setCompactMenuMode(!idle)
        // Paint the requested state immediately. A morphing vector plus the ripple
        // must not compete with window compaction and the target app's first frame.
        viewBinding.btnPlay.setImageDrawable(if (idle || preparedControls) playIcon else pauseIcon)
        viewBinding.btnPlay.setMenuLabel(context.getString(if (idle || preparedControls) com.xm.zidonghua.core.ui.R.string.editor_menu_start else HelpR.string.menu_help_pause_label))
        viewBinding.btnPlay.contentDescription = context.getString(
            if (idle || preparedControls) HelpR.string.menu_help_start_name else HelpR.string.menu_help_pause_name)
        if (!preparedControls) setMenuItemsVisibility(mapOf(viewBinding.btnRuleDebug to idle, viewBinding.btnStop to idle,
            viewBinding.btnClickList to idle), helpVisible = idle)
    }

    private fun updateProjectionErrorBadge(captureRequirementSatisfied: Boolean) {
        viewBinding.errorBadge.visibility = if (captureRequirementSatisfied) View.GONE else View.VISIBLE
    }

    private fun showScenarioConfigDialog() =
        overlayManager.navigateTo(
            context = context,
            newOverlay = ScenarioDialog(
                onConfigDiscarded = viewModel::cancelScenarioChanges,
                onConfigSaved = { viewModel.saveScenarioChanges() },
            ),
            hideCurrent = true,
        )

    private fun showStopVolumeDownTipDialog() {
        tipsNavigator.showTipDialog(context, Tip.STOP_WITH_VOLUME_DOWN) {
            viewModel.toggleDetection(context)
        }
    }

    private fun showNativeLibErrorDialogIfNeeded(haveError: Boolean) {
        if (!haveError) return

        MaterialAlertDialogBuilder(context.getAppThemeContext(R.style.AppTheme))
            .setTitle(R.string.dialog_overlay_title_warning)
            .setMessage(R.string.error_dialog_message_error_native_lib)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                onStopClicked()
            }
            .create()
            .showAsOverlay()
    }

    private fun showScreenCaptureErrorDialogIfNeeded(haveError: Boolean) {
        if (!haveError) return

        MaterialAlertDialogBuilder(context.getAppThemeContext(R.style.AppTheme))
            .setTitle(R.string.dialog_overlay_title_warning)
            .setMessage(R.string.error_dialog_message_screen_capture_unsupported)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                onStopClicked()
            }
            .create()
            .showAsOverlay()
    }

    private fun showExecutionErrorDialogIfNeeded(reason: com.xm.zidonghua.core.base.diagnostics.DiagnosticReason?) {
        if (reason == null) return
        viewModel.clearExecutionError()
        MaterialAlertDialogBuilder(context.getAppThemeContext(R.style.AppTheme))
            .setTitle(R.string.dialog_overlay_title_warning)
            .setMessage(when (reason) {
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.INPUT_TIMEOUT -> R.string.unified_execution_input_timeout
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.TARGET_NOT_OBSERVED -> R.string.unified_execution_launch_unconfirmed
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.NAVIGATION_NOT_SETTLED -> R.string.unified_execution_navigation_unsettled
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.TIMEOUT -> R.string.unified_execution_timeout
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.UI_NOT_READY -> R.string.unified_execution_ui_not_ready
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.DISPLAY_CHANGED -> R.string.unified_execution_display_changed
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.FRAME_UNAVAILABLE -> R.string.unified_execution_frame
                com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.MISSING_RESOURCE -> R.string.unified_execution_resource
                else -> R.string.unified_execution_failed
            })
            .setPositiveButton(android.R.string.ok) { _, _ -> onStopClicked() }
            .create()
            .showAsOverlay()
    }

    private fun showRestartMediaProjectionScreen() {
        overlayManager.navigateTo(
            context = context,
            newOverlay = newRestartMediaProjectionStarterOverlay(context),
            hideCurrent = true,
        )
    }

}
