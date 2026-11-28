/*
 * Copyright (C) 2026 Kevin Buzeau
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
package com.xm.zidonghua.recording.ui

import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.common.overlays.menu.MenuItemHelp
import com.xm.zidonghua.core.common.overlays.R as HelpR

import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Path
import com.xm.zidonghua.core.base.gesture.touchFrame
import com.xm.zidonghua.core.base.gesture.motionEvent
import com.xm.zidonghua.core.base.isStopScenarioKey
import android.graphics.PointF
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup

import androidx.core.graphics.toPoint
import androidx.core.graphics.Insets
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.xm.zidonghua.core.ui.utils.applySafeDrawingMargins
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.R
import com.xm.zidonghua.core.common.actions.gesture.buildSingleStroke
import com.xm.zidonghua.core.common.actions.gesture.line
import com.xm.zidonghua.core.common.actions.gesture.moveTo
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.recording.RecordingDraft
import com.xm.zidonghua.feature.smart.config.ui.recording.RecordingRulesDialog
import com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionsDialog
import com.xm.zidonghua.feature.smart.config.ui.action.brief.showManualRecordingItem
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.core.domain.model.action.SystemAction.Type as SystemActionType
import com.xm.zidonghua.core.ui.views.gesturerecord.RecordedGesture
import com.xm.zidonghua.databinding.OverlayRecorderMenuBinding
import com.xm.zidonghua.databinding.OverlayRecorderSurfaceBinding
import com.xm.zidonghua.recording.di.RecordingCaptureEntryPoint

import dagger.hilt.EntryPoints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.io.PrintWriter

internal class RecorderMenu(private val draft: RecordingDraft) : OverlayMenu(theme = R.style.AppTheme) {

    private val entryPoint: RecordingCaptureEntryPoint by lazy {
        EntryPoints.get(context.applicationContext, RecordingCaptureEntryPoint::class.java)
    }

    private lateinit var viewBinding: OverlayRecorderMenuBinding
    private lateinit var surfaceBinding: OverlayRecorderSurfaceBinding
    private var gestureReplayJob: Job? = null
    private var recorderState: UnifiedRecorderState = UnifiedRecorderState.READY
    private val recordingSession = RecordingSession()
    private var confirmed = false
    private var statusJob: Job? = null
    private var capturesSystemInput = false
    private var inputCaptureGeneration = 0L
    private var passiveRecording = false
    private var motionTarget = UnifiedMotionTarget.NONE
    private var motionDownTimeMs = 0L
    private var lastMovementTimeMs = 0L
    private var lastMovementX = 0f
    private var lastMovementY = 0f
    private var heldAtEndMs = 0L
    private var lastPreviewTimeMs = 0L
    private var lastReplayPrepareMs = 0L
    private val controlFilter = RecorderControlFilter()
    private val navigationKeys = RecordingNavigationKeys()
    private var replayStopKeyHeld = false
    private var resumeAfterStepEditor = false

    @SuppressLint("ClickableViewAccessibility") // The usual click listener remains available to accessibility.
    override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup {
        viewBinding = OverlayRecorderMenuBinding.inflate(layoutInflater)
        surfaceBinding = OverlayRecorderSurfaceBinding.inflate(layoutInflater).apply {
            recordingStatusPanel.applySafeDrawingMargins { displayConfigManager.displayConfig.safeDrawingInsets }
            textInstruction.setText(R.string.message_recording_recorder_instruction)
            gestureRecordView.gestureCaptureListener = listener@ { gesture, isFinished ->
                if (recordingSession.isPaused || recorderState == UnifiedRecorderState.REPLAYING) return@listener

                when {
                    gesture == null -> showDefaultInstruction()
                    isFinished -> {
                        processFinishedGesture(gesture)
                    }
                    else -> {
                        recorderState = UnifiedRecorderState.CAPTURING
                        val now = SystemClock.uptimeMillis()
                        if (!passiveRecording && now - lastPreviewTimeMs >= 80L) {
                            textInstruction.text = gesture.getPreviewMessage(context)
                            lastPreviewTimeMs = now
                        }
                    }
                }
            }
        }

        viewBinding.btnBack.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && recorderState == UnifiedRecorderState.REPLAYING && gestureReplayJob?.isActive == true) {
                gestureReplayJob?.cancel()
                back()
                true
            } else false
        }

        statusJob?.cancel()
        statusJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                entryPoint.editionRepository().editionState.allEditedEventsFlow.collect { renderRecordingState() }
            }
        }
        return viewBinding.root
    }

    override fun onCreateOverlayView(): View = surfaceBinding.root

    override fun onCreate() {
        super.onCreate()
        // Pausing exposes editing controls; it must not debounce the edit tap that follows.
        viewBinding.btnPauseRecording.setOnClickListener {
            if (lifecycle.currentState == Lifecycle.State.RESUMED) onMenuItemClicked(R.id.btn_pause_recording)
        }
    }

    override fun onOrientationChanged() {
        stopInputCapture()
        recorderState = UnifiedRecorderState.READY
        surfaceBinding.gestureRecordView.clearAndHide()
        super.onOrientationChanged()
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) startInputCapture()
    }

    private var diagnosticRecording: DiagnosticSpan? = null

    override fun onResume() {
        if (!com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) { finish(); return }
        diagnosticRecording?.finish(DiagnosticOutcome.CANCELLED, DiagnosticReason.STALE_SESSION)
        diagnosticRecording = DiagnosticLog.begin(DiagnosticOperation.RECORDING,
            mapOf(DiagnosticMetric.MODE to if (draft.isRules) 0L else 1L), sampled = false)
        super.onResume()
        // The child only requests resumption. Capture starts here, after navigation has
        // removed the editor and the menu's show transition has completed.
        if (resumeAfterStepEditor) {
            resumeAfterStepEditor = false
            if (validateRecordingStructure()) recordingSession.resume()
        }
        if (!recordingSession.isPaused) DiagnosticLog.record(DiagnosticEvent.RECORDING_STARTED)
        if (recorderState != UnifiedRecorderState.REPLAYING) {
            recorderState = UnifiedRecorderState.READY
            setMenuTouchable(true)
            setOverlayViewVisibility(true)
            surfaceBinding.gestureRecordView.visibility = View.VISIBLE
        }
        recordingSession.captureReady(SystemClock.uptimeMillis())
        renderRecordingState()
        if (recorderState == UnifiedRecorderState.READY) startInputCapture()
    }

    override fun onPause() {
        diagnosticRecording?.finish()
        diagnosticRecording = null
        DiagnosticLog.record(DiagnosticEvent.RECORDING_STOPPED)
        gestureReplayJob?.cancel()
        finishPassiveGesture()
        stopInputCapture()
        navigationKeys.reset()
        if (recorderState == UnifiedRecorderState.CAPTURING) {
            surfaceBinding.gestureRecordView.clearAndHide()
            recorderState = UnifiedRecorderState.READY
        }
        super.onPause()
    }

    override fun onStop() {
        stopInputCapture()
        super.onStop()
    }

    override fun onDestroy() {
        stopInputCapture()
        gestureReplayJob?.cancel()
        super.onDestroy()
        if (!confirmed) draft.cancel()
    }

    override fun onMenuHelpOpening(): Boolean {
        if (recorderState == UnifiedRecorderState.REPLAYING) {
            android.widget.Toast.makeText(context, HelpR.string.menu_help_recorder_busy, android.widget.Toast.LENGTH_SHORT).show()
            return false
        }
        pauseRecording()
        return true
    }

    override fun menuHelpNotice(): CharSequence = context.getString(HelpR.string.menu_help_recorder_notice)

    override fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
        R.id.btn_back -> menuHelp(view, HelpR.string.menu_help_recorder_discard)
        R.id.btn_confirm -> menuHelp(view, HelpR.string.menu_help_recorder_finish)
        R.id.btn_pause_recording -> menuHelp(view, if (recordingSession.isPaused)
            HelpR.string.menu_help_recorder_resume else HelpR.string.menu_help_recorder_pause)
        R.id.btn_add_step -> menuHelp(view, HelpR.string.menu_help_recorder_add)
        R.id.btn_steps -> menuHelp(view, HelpR.string.menu_help_recorder_steps)
        else -> super.menuItemHelp(view)
    }

    override fun onMenuItemClicked(viewId: Int) {
        if (recorderState == UnifiedRecorderState.REPLAYING && viewId != R.id.btn_back) return
        when (viewId) {
            R.id.btn_back -> back()
            R.id.btn_confirm -> onConfirmClicked()
            R.id.btn_add_step -> openAddStepDialog()
            R.id.btn_steps -> {
                pauseRecording()
                overlayManager.navigateTo(context, if (draft.isRules) RecordingRulesDialog() else ActionsDialog(), hideCurrent = true)
            }
            R.id.btn_pause_recording -> {
                if (recordingSession.isPaused) {
                    if (!validateRecordingStructure()) return
                    recordingSession.resume()
                    recorderState = UnifiedRecorderState.READY
                    renderRecordingState()
                    startInputCapture()
                } else pauseRecording()
            }
        }
    }

    private fun validateRecordingStructure(): Boolean = true

    override fun back() {
        if (!confirmed && draft.insertedOperations > 0) {
            context.showCloseWithoutSavingDialog { draft.cancel(); super.back() }
        } else { if (!confirmed) draft.cancel(); super.back() }
    }

    private fun onConfirmClicked() {
        finishPassiveGesture()
        if (recorderState == UnifiedRecorderState.REPLAYING) return
        draft.confirm(); confirmed = true; super.back()
    }

    private fun openAddStepDialog() {
        pauseRecording()
        showManualRecordingItem(draft)
    }

    private fun computePendingGapDuration(referenceTimeMs: Long): Long? =
        recordingSession.gapBefore(referenceTimeMs, preserveTiming = passiveRecording)

    private fun finishPassiveGesture() {
        if (!passiveRecording || recordingSession.isPaused) return
        val gesture = surfaceBinding.gestureRecordView.takeOpenGesture(SystemClock.uptimeMillis()) ?: return
        storeFinishedGesture(gesture, null)
        recorderState = UnifiedRecorderState.READY
    }

    private fun pauseRecording() {
        diagnosticRecording?.phase(DiagnosticPhase.PAUSED)
        finishPassiveGesture()
        recordingSession.pause()
        stopInputCapture()
        navigationKeys.reset()
        recorderState = UnifiedRecorderState.READY
        surfaceBinding.gestureRecordView.clearAndHide()
        setMenuTouchable(true)
        setOverlayViewVisibility(true)
        renderRecordingState()
    }

    private fun renderRecordingState() {
        val paused = recordingSession.isPaused
        setMenuItemsVisibility(mapOf(
            viewBinding.btnBack to paused,
            viewBinding.btnAddStep to paused,
            viewBinding.btnSteps to paused,
        ), helpVisible = paused)
        val count = draft.insertedOperations
        surfaceBinding.textStatus.text = context.getString(
            if (paused) R.string.unified_recording_paused else R.string.unified_recording_active,
            context.getString(if (draft.isRules) R.string.recording_rule else R.string.recording_action), count, draft.gap.index() + 1)
        surfaceBinding.textInstruction.isVisible = paused || recorderState == UnifiedRecorderState.STARTING
        viewBinding.btnPauseRecording.setImageResource(if (recordingSession.isPaused)
            com.xm.zidonghua.core.ui.R.drawable.ic_play_arrow
        else com.xm.zidonghua.core.ui.R.drawable.ic_pause)
        viewBinding.btnPauseRecording.setMenuLabel(context.getString(if (recordingSession.isPaused) com.xm.zidonghua.core.ui.R.string.editor_menu_continue else com.xm.zidonghua.core.ui.R.string.editor_menu_pause))
        viewBinding.btnPauseRecording.contentDescription = context.getString(if (recordingSession.isPaused)
            R.string.recording_recorder_resume else R.string.recording_recorder_pause)
        if (recordingSession.isPaused) {
            setOverlayViewTouchable(false)
            surfaceBinding.gestureRecordView.visibility = View.INVISIBLE
            surfaceBinding.textInstruction.setText(R.string.recording_recorder_paused_hint)
        }
    }

    private fun showDefaultInstruction() {
        if (recordingSession.isPaused) { renderRecordingState(); return }
        if (recorderState == UnifiedRecorderState.REPLAYING) return
        recorderState = UnifiedRecorderState.READY
        surfaceBinding.textInstruction.setText(when {
            passiveRecording -> R.string.recording_shizuku_recording
            capturesSystemInput -> R.string.message_recording_recorder_navigation_instruction
            else -> R.string.message_recording_recorder_instruction
        })
    }

    private fun showAddedStepInstruction(step: SystemAction) {
        surfaceBinding.textInstruction.text = step.name
    }

    /**
     * Defer the recorder completion work until after the current touch event returns.
     * Updating overlay windows inline from ACTION_UP can stall the input pipeline and ANR the app.
     */
    private fun processFinishedGesture(
        gesture: RecordedGesture,
        forcedNavigation: SystemActionType? = null,
        replayNavigation: Boolean = true,
    ) {
        val navigation = forcedNavigation ?: if (capturesSystemInput || passiveRecording) {
            val insets = ViewCompat.getRootWindowInsets(surfaceBinding.root)
            gesture.navigationAction(
                screenSize = displayConfigManager.displayConfig.sizePx,
                gestureInsets = insets?.getInsets(WindowInsetsCompat.Type.systemGestures()) ?: Insets.NONE,
                navigationInsets = insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()) ?: Insets.NONE,
                heldAtEndMs = heldAtEndMs,
                minimumTravelPx = context.resources.displayMetrics.density * 24f,
            )
        } else null
        if (passiveRecording || !replayNavigation) {
            try {
                val step = storeFinishedGesture(gesture, navigation)
                recorderState = UnifiedRecorderState.READY
                if (step != null) showAddedStepInstruction(step)
                else surfaceBinding.textInstruction.text = gesture.getRecordedMessage(context)
            } catch (_: IllegalArgumentException) { recordingDisplayChanged() }
            return
        }
        recorderState = UnifiedRecorderState.REPLAYING
        surfaceBinding.root.post {
            stopInputCapture()
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@post
            val navigationStep = try { storeFinishedGesture(gesture, navigation) }
                catch (_: IllegalArgumentException) { recordingDisplayChanged(); return@post }
            replayRecordedGesture(gesture, navigationStep, replayNavigation)
        }
    }

    private fun storeFinishedGesture(gesture: RecordedGesture, navigation: SystemActionType?): SystemAction? = DiagnosticLog.traceSync(
        DiagnosticOperation.RECORDING_CAPTURE, mapOf(DiagnosticMetric.KIND to when (gesture) {
            is RecordedGesture.Touch -> DiagnosticKind.TOUCH.code; is RecordedGesture.Click -> DiagnosticKind.CLICK.code
            is RecordedGesture.Swipe -> DiagnosticKind.SWIPE.code }), sampled = true,
        parent = diagnosticRecording?.context ?: DiagnosticLog.context) { _ ->
        val size = displayConfigManager.displayConfig.sizePx
        val builder = entryPoint.editionRepository().editedItemsBuilder
        var system: SystemAction? = null
        draft.insert(computePendingGapDuration(gesture.startTimeMs)) { owner ->
            val actionId = builder.newActionIdentifier()
            if (navigation != null) {
                val type = when (navigation) { SystemActionType.BACK -> SystemAction.Type.BACK
                    SystemActionType.HOME -> SystemAction.Type.HOME; SystemActionType.RECENT_APPS -> SystemAction.Type.RECENT_APPS }
                SystemAction(actionId, owner.id, context.getString(navigation.getAddedMessageRes()), 0, type).also { system = it }
            } else when (gesture) {
                is RecordedGesture.Touch -> Touch(actionId, owner.id, context.getString(com.xm.zidonghua.feature.smart.config.R.string.unified_touch_title), gesture = gesture.gesture, referenceWidth = size.x, referenceHeight = size.y)
                is RecordedGesture.Click -> Click(actionId, owner.id, context.getString(com.xm.zidonghua.feature.smart.config.R.string.item_click_title), 0,
                    gesture.durationMs.coerceAtLeast(1), Click.PositionType.USER_SELECTED, gesture.position.toPoint())
                is RecordedGesture.Swipe -> Swipe(actionId, owner.id, context.getString(com.xm.zidonghua.feature.smart.config.R.string.item_swipe_title), 0,
                    gesture.durationMs.coerceAtLeast(1), gesture.from.toPoint(), gesture.to.toPoint())
            }
        }
        recordingSession.gestureFinished(gesture.endTimeMs)
        renderRecordingState()
        system
    }

    private fun recordingDisplayChanged() {
        stopInputCapture()
        recorderState = UnifiedRecorderState.READY
        surfaceBinding.gestureRecordView.clearAndHide()
        android.widget.Toast.makeText(context, R.string.recording_recording_display_changed, android.widget.Toast.LENGTH_LONG).show()
        back()
    }

    private fun replayRecordedGesture(gesture: RecordedGesture, navigationStep: SystemAction?, replayNavigation: Boolean) {
        val previousJob = gestureReplayJob
        gestureReplayJob = lifecycleScope.launch(Dispatchers.Main + DiagnosticContextElement(diagnosticRecording?.context ?: DiagnosticLog.context)) {
            previousJob?.join()
            try {
                recorderState = UnifiedRecorderState.REPLAYING
                surfaceBinding.textInstruction.text = context.getString(
                    R.string.message_recording_recorder_replaying,
                    com.xm.zidonghua.core.ui.utils.formatDuration(gesture.durationMs),
                )
                setOverlayViewTouchable(false)
                val crossesControls = gesture !is RecordedGesture.Touch || getMenuScreenBounds().let { bounds ->
                    gesture.gesture.mayIntersect(bounds.left.toFloat() - 16, bounds.top.toFloat() - 16,
                        bounds.right.toFloat() + 16, bounds.bottom.toFloat() + 16)
                }
                setMenuTouchable(!crossesControls)
                if (crossesControls && gesture is RecordedGesture.Touch)
                    android.widget.Toast.makeText(context, R.string.recording_touch_stop_key, android.widget.Toast.LENGTH_LONG).show()
                val prepareStart = SystemClock.uptimeMillis()
                awaitRecorderInputFrames()
                lastReplayPrepareMs = SystemClock.uptimeMillis() - prepareStart
                if (navigationStep == null) {
                    check(if (gesture is RecordedGesture.Touch) entryPoint.androidActionExecutor().dispatchTouchGesture(gesture.gesture)
                        else entryPoint.androidActionExecutor().dispatchGestureWithResult(gesture.toGestureDescription())) { "Recording gesture replay failed" }
                } else {
                    if (replayNavigation) {
                        entryPoint.androidActionExecutor().performGlobalAction(when (navigationStep.type) {
                            SystemAction.Type.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
                            SystemAction.Type.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
                            SystemAction.Type.RECENT_APPS -> AccessibilityService.GLOBAL_ACTION_RECENTS
                        })
                    }
                }
                entryPoint.gestureActionExecutor().onScenarioLoopFinished()
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) {
                DiagnosticLog.record(DiagnosticEvent.RECORDING_FAILED, failure = failure)
                android.widget.Toast.makeText(context, R.string.recording_execution_failed, android.widget.Toast.LENGTH_LONG).show()
            } finally {
                recorderState = UnifiedRecorderState.READY
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                    surfaceBinding.gestureRecordView.visibility = View.VISIBLE
                    setMenuTouchable(true)
                    setOverlayViewVisibility(true)
                    recordingSession.captureReady(SystemClock.uptimeMillis())
                    if (navigationStep == null) surfaceBinding.textInstruction.text = gesture.getRecordedMessage(context)
                    else showAddedStepInstruction(navigationStep)
                    startInputCapture()
                }
            }
        }
    }

    private fun recordCaptureMode(mode: Long) {
        diagnosticRecording?.let { span ->
            span.phase(DiagnosticPhase.EXECUTING)
            DiagnosticLog.record(DiagnosticEvent.OPERATION_PHASE, span.context.metrics() + mapOf(
                DiagnosticMetric.OPERATION to DiagnosticOperation.RECORDING.code,
                DiagnosticMetric.PHASE to DiagnosticPhase.EXECUTING.code, DiagnosticMetric.MODE to mode))
        }
    }

    private fun startInputCapture() {
        // BaseOverlay calls onResume before advancing its lifecycle from STARTED to RESUMED.
        if (recordingSession.isPaused || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            renderRecordingState()
            return
        }
        val captureGeneration = ++inputCaptureGeneration
        if (entryPoint.shizukuRecordingController().enabled.value) {
            diagnosticRecording?.phase(DiagnosticPhase.PREPARING)
            passiveRecording = true
            surfaceBinding.gestureRecordView.previewEnabled = false
            recorderState = UnifiedRecorderState.STARTING
            setOverlayViewTouchable(false)
            surfaceBinding.gestureRecordView.visibility = View.INVISIBLE
            surfaceBinding.textInstruction.setText(R.string.recording_shizuku_starting)
            renderRecordingState()
            val size = displayConfigManager.displayConfig.sizePx
            entryPoint.shizukuRecordingController().start(
                this, size.x, size.y, context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).rotation,
                onEvent = ::onRecordingMotionEvent,
                onStarted = {
                    if (captureGeneration != inputCaptureGeneration || recordingSession.isPaused) return@start
                    recordCaptureMode(1L)
                    recorderState = UnifiedRecorderState.READY
                    recordingSession.captureReady(SystemClock.uptimeMillis())
                    surfaceBinding.textInstruction.setText(R.string.recording_shizuku_recording)
                    renderRecordingState()
                },
                onUnavailable = {
                    // Permission/binder failure can be synchronous inside onResume, before
                    // BaseOverlay advances STARTED to RESUMED. Use the same capture boundary
                    // as startInputCapture so this first attempt can fall back immediately.
                    if (captureGeneration == inputCaptureGeneration && !recordingSession.isPaused &&
                        lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        passiveRecording = false
                        surfaceBinding.gestureRecordView.clearAndHide()
                        recorderState = UnifiedRecorderState.READY
                        recordingSession.captureReady(SystemClock.uptimeMillis())
                        android.widget.Toast.makeText(context, R.string.recording_shizuku_fallback, android.widget.Toast.LENGTH_LONG).show()
                        startOrdinaryInputCapture()
                    }
                },
            )
            return
        }
        startOrdinaryInputCapture()
    }

    private fun startOrdinaryInputCapture() {
        if (recordingSession.isPaused) { renderRecordingState(); return }
        passiveRecording = false
        surfaceBinding.gestureRecordView.previewEnabled = true
        surfaceBinding.gestureRecordView.visibility = View.VISIBLE
        capturesSystemInput = entryPoint.recordingInput().start(this, ::onRecordingMotionEvent)
        recordCaptureMode(if (capturesSystemInput) 2L else 0L)
        // Accessibility input is routed directly to GestureRecordView; the overlay needn't consume it too.
        setOverlayViewTouchable(!capturesSystemInput)
        if (surfaceBinding.textInstruction.text == context.getString(R.string.recording_shizuku_starting) ||
            surfaceBinding.textInstruction.text == context.getString(R.string.recording_recorder_paused_hint)) showDefaultInstruction()
        if (capturesSystemInput && surfaceBinding.textInstruction.text == context.getString(R.string.message_recording_recorder_instruction)) {
            surfaceBinding.textInstruction.setText(R.string.message_recording_recorder_navigation_instruction)
        }
        renderRecordingState()
    }

    private fun stopInputCapture() {
        inputCaptureGeneration++
        entryPoint.shizukuRecordingController().stop(this)
        passiveRecording = false
        entryPoint.recordingInput().stop(this)
        capturesSystemInput = false
        motionTarget = UnifiedMotionTarget.NONE
        controlFilter.reset()
    }

    /** Route recorder controls locally; all other touch sequences keep absolute screen coordinates. */
    private fun onRecordingMotionEvent(event: MotionEvent) {
        if (recordingSession.isPaused || recorderState == UnifiedRecorderState.REPLAYING || recorderState == UnifiedRecorderState.STARTING ||
            !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            motionDownTimeMs = event.downTime
            lastMovementTimeMs = event.eventTime
            lastMovementX = event.rawX
            lastMovementY = event.rawY
            heldAtEndMs = 0L
            val location = IntArray(2)
            viewBinding.root.getLocationOnScreen(location)
            motionTarget = if (event.rawX >= location[0] && event.rawX < location[0] + viewBinding.root.width &&
                event.rawY >= location[1] && event.rawY < location[1] + viewBinding.root.height) UnifiedMotionTarget.MENU else UnifiedMotionTarget.SURFACE
        }
        val target = motionTarget
        val movementThreshold = context.resources.displayMetrics.density * 4f
        if (kotlin.math.abs(event.rawX - lastMovementX) >= movementThreshold ||
            kotlin.math.abs(event.rawY - lastMovementY) >= movementThreshold) {
            lastMovementTimeMs = event.eventTime
            lastMovementX = event.rawX
            lastMovementY = event.rawY
        }
        if (event.actionMasked == MotionEvent.ACTION_UP) heldAtEndMs = event.eventTime - lastMovementTimeMs
        // Keep one down time for the sequence, including separately injected test events.
        // MotionEvent.downTime has no public setter; obtain preserves all pointer metadata.
        val copy = if (passiveRecording && target == UnifiedMotionTarget.SURFACE) {
            val location = IntArray(2).also(viewBinding.root::getLocationOnScreen)
            val frame = controlFilter.filter(event.touchFrame(absolute = true)) { p ->
                p.x >= location[0] && p.x < location[0] + viewBinding.root.width &&
                    p.y >= location[1] && p.y < location[1] + viewBinding.root.height
            } ?: return
            frame.motionEvent(motionDownTimeMs)
        } else MotionEvent.obtain(event) // Preserve batched historical points and every pointer.
        try {
            when (target) {
                UnifiedMotionTarget.MENU -> {
                    if (passiveRecording) return
                    val location = IntArray(2)
                    viewBinding.root.getLocationOnScreen(location)
                    copy.setLocation(event.rawX - location[0], event.rawY - location[1])
                    viewBinding.root.dispatchTouchEvent(copy)
                }
                UnifiedMotionTarget.SURFACE -> {
                    if (!passiveRecording) copy.setLocation(event.rawX, event.rawY)
                    surfaceBinding.gestureRecordView.onTouchEvent(copy)
                }
                UnifiedMotionTarget.NONE -> Unit
            }
        } finally {
            copy.recycle()
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) motionTarget = UnifiedMotionTarget.NONE
        }
    }

    override fun onKeyEvent(keyEvent: KeyEvent): Boolean {
        if (keyEvent.isStopScenarioKey()) {
            if (keyEvent.action == KeyEvent.ACTION_DOWN && gestureReplayJob?.isActive == true) {
                replayStopKeyHeld = true
                gestureReplayJob?.cancel()
                return true
            }
            if (keyEvent.action == KeyEvent.ACTION_UP && replayStopKeyHeld) {
                replayStopKeyHeld = false
                return true
            }
        }
        return navigationKeys.onKeyEvent(keyEvent, !recordingSession.isPaused && recorderState == UnifiedRecorderState.READY) { navigation ->
            processFinishedGesture(
                RecordedGesture.Click(PointF(), keyEvent.downTime, keyEvent.eventTime), navigation,
                replayNavigation = false,
            )
        }
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        super.dump(writer, prefix)
        val insets = ViewCompat.getRootWindowInsets(surfaceBinding.root)
        writer.append(prefix).println("* Recorder: state=$recorderState; paused=${recordingSession.isPaused}; cursor=${draft.gap.index()}; items=${draft.itemCount}; systemInput=$capturesSystemInput; passive=$passiveRecording; replayPrepareMs=$lastReplayPrepareMs; gestures=${insets?.getInsets(WindowInsetsCompat.Type.systemGestures())}; navigation=${insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())}")
    }

    private fun RecordedGesture.getPreviewMessage(context: Context): String =
        when (this) {
            is RecordedGesture.Touch -> context.getString(com.xm.zidonghua.feature.smart.config.R.string.recording_touch_summary, gesture.maxPointers, gesture.strokes.size, gesture.durationMs)
            is RecordedGesture.Click -> context.getString(
                R.string.message_recording_recorder_preview_click,
                position.x.roundToInt(),
                position.y.roundToInt(),
            )

            is RecordedGesture.Swipe -> context.getString(
                R.string.message_recording_recorder_preview_swipe,
                from.x.roundToInt(),
                from.y.roundToInt(),
                to.x.roundToInt(),
                to.y.roundToInt(),
            )
        }

    private fun RecordedGesture.getRecordedMessage(context: Context): String =
        when (this) {
            is RecordedGesture.Touch -> context.getString(com.xm.zidonghua.feature.smart.config.R.string.recording_touch_summary, gesture.maxPointers, gesture.strokes.size, gesture.durationMs)
            is RecordedGesture.Click -> context.getString(
                R.string.message_recording_recorder_added_click,
                position.x.roundToInt(),
                position.y.roundToInt(),
            )

            is RecordedGesture.Swipe -> context.getString(
                R.string.message_recording_recorder_added_swipe,
                from.x.roundToInt(),
                from.y.roundToInt(),
                to.x.roundToInt(),
                to.y.roundToInt(),
            )
        }

    private fun RecordedGesture.toGestureDescription(): GestureDescription =
        when (this) {
            is RecordedGesture.Touch -> error("Touch timelines use the coordinated executor")
            is RecordedGesture.Click -> GestureDescription.Builder().buildSingleStroke(
                path = Path().apply { moveTo(position.toPoint(), null) },
                durationMs = durationMs,
                random = null,
            )

            is RecordedGesture.Swipe -> GestureDescription.Builder().buildSingleStroke(
                path = Path().apply { line(from.toPoint(), to.toPoint(), null) },
                durationMs = durationMs,
                random = null,
            )
        }
}

private enum class UnifiedRecorderState {
    STARTING,
    READY,
    CAPTURING,
    REPLAYING,
}

private enum class UnifiedMotionTarget { NONE, MENU, SURFACE }
