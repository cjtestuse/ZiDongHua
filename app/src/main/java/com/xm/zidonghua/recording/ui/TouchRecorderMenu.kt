package com.xm.zidonghua.recording.ui

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.isStopScenarioKey
import com.xm.zidonghua.core.common.overlays.menu.MenuItemHelp
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.ui.utils.applySafeDrawingMargins
import com.xm.zidonghua.databinding.OverlayRecorderSurfaceBinding
import com.xm.zidonghua.databinding.OverlayTouchRecorderMenuBinding
import com.xm.zidonghua.recording.di.RecordingCaptureEntryPoint
import dagger.hilt.EntryPoints
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Captures a draft only. It never appends steps, pauses or mutates an edition repository. */
internal class TouchRecorderMenu(private val onRecorded: (TouchGesture) -> Unit) : OverlayMenu(R.style.AppTheme) {
    private val entryPoint by lazy { EntryPoints.get(context.applicationContext, RecordingCaptureEntryPoint::class.java) }
    private lateinit var views: OverlayTouchRecorderMenuBinding
    private lateinit var surface: OverlayRecorderSurfaceBinding
    private val session = SingleTouchRecordingSession()
    private val filter = RecorderControlFilter()
    private var passive = false
    private var accessibilityInput = false
    private var menuSequence = false
    private var replayJob: Job? = null
    private var diagnostic: DiagnosticSpan? = null
    private var accepted = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup {
        views = OverlayTouchRecorderMenuBinding.inflate(layoutInflater)
        surface = OverlayRecorderSurfaceBinding.inflate(layoutInflater)
        surface.recordingStatusPanel.applySafeDrawingMargins { displayConfigManager.displayConfig.safeDrawingInsets }
        // Older Android versions capture from this overlay. Newer ones use accessibility input.
        surface.gestureRecordView.setOnTouchListener { _, event -> onRecordingMotionEvent(event); true }
        return views.root
    }
    override fun onCreateOverlayView(): View = surface.root

    override fun onResume() {
        if (!com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) { finish(); return }
        super.onResume()
        prepare()
    }
    override fun onPause() {
        stopInput()
        replayJob?.cancel()
        diagnostic?.finish(if (accepted) DiagnosticOutcome.COMPLETED else DiagnosticOutcome.CANCELLED,
            if (accepted) DiagnosticReason.NONE else DiagnosticReason.USER_OR_CALLER_CANCELLED)
        diagnostic = null
        session.reset()
        super.onPause()
    }
    override fun onDestroy() {
        stopInput()
        replayJob?.cancel()
        session.close()
        super.onDestroy()
    }
    override fun back() {
        stopInput()
        session.close()
        replayJob?.cancel()
        super.back()
    }
    override fun onOrientationChanged() {
        val interrupted = session.state != SingleTouchRecordingSession.State.PREPARING
        stopInput()
        replayJob?.cancel()
        diagnostic?.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.DISPLAY_CHANGED)
        diagnostic = null
        session.reset()
        super.onOrientationChanged()
        if (interrupted) Toast.makeText(context, R.string.recording_touch_rotation_retry, Toast.LENGTH_LONG).show()
        prepare()
    }
    private fun prepare() {
        session.reset()
        setOverlayViewTouchable(false)
        setOverlayViewVisibility(true)
        setMenuTouchable(true)
        surface.gestureRecordView.visibility = View.INVISIBLE
        surface.textStatus.setText(R.string.recording_touch_record_prepare)
        surface.textInstruction.visibility = View.VISIBLE
        surface.textInstruction.setText(R.string.recording_touch_record_prepare_hint)
        setMenuItemsVisibility(mapOf(views.btnTouchStart to true), helpVisible = true)
    }
    override fun onMenuItemClicked(viewId: Int) {
        when (viewId) {
            R.id.btn_touch_start -> try {
                startCapture()
            } catch (failure: Exception) {
                diagnostic?.finish(DiagnosticOutcome.FAILED,
                    if (failure is SecurityException) DiagnosticReason.PERMISSION_DENIED else DiagnosticReason.EXCEPTION, failure)
                stopInput()
                prepare()
                Toast.makeText(context, R.string.recording_touch_record_start_failed, Toast.LENGTH_LONG).show()
            }
            R.id.btn_back -> back()
        }
    }
    override fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
        R.id.btn_touch_start -> menuHelp(view, R.string.recording_touch_record_prepare_hint)
        R.id.btn_back -> menuHelp(view, R.string.recording_touch_record_cancel_help)
        else -> super.menuItemHelp(view)
    }
    private fun startCapture() {
        if (!session.start()) return
        diagnostic = DiagnosticLog.begin(DiagnosticOperation.RECORDING,
            mapOf(DiagnosticMetric.KIND to DiagnosticKind.TOUCH_STEP.code, DiagnosticMetric.MODE to -1L), sampled = false)
        diagnostic?.phase(DiagnosticPhase.PREPARING)
        setMenuItemsVisibility(mapOf(views.btnTouchStart to false), helpVisible = false)
        surface.textInstruction.visibility = View.GONE
        surface.textStatus.setText(R.string.recording_touch_record_active)
        if (entryPoint.shizukuRecordingController().enabled.value) {
            passive = true
            surface.textStatus.setText(R.string.recording_shizuku_starting)
            setOverlayViewTouchable(false)
            val display = displayConfigManager.displayConfig
            entryPoint.shizukuRecordingController().start(this, display.sizePx.x, display.sizePx.y,
                context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).rotation,
                onEvent = ::onRecordingMotionEvent,
                onStarted = { if (session.state == SingleTouchRecordingSession.State.STARTING) ready(1) },
                onUnavailable = {
                    if (session.state == SingleTouchRecordingSession.State.STARTING || session.state == SingleTouchRecordingSession.State.RECORDING) {
                        diagnostic?.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SERVICE_UNAVAILABLE)
                        stopInput()
                        session.reset()
                        prepare()
                        // Never replay a partially observed passive gesture a second time.
                        Toast.makeText(context, R.string.recording_touch_record_unavailable, Toast.LENGTH_LONG).show()
                    }
                })
        } else {
            accessibilityInput = entryPoint.recordingInput().start(this, ::onRecordingMotionEvent)
            surface.gestureRecordView.visibility = View.VISIBLE
            setOverlayViewTouchable(!accessibilityInput)
            ready(if (accessibilityInput) 2 else 0)
        }
    }
    private fun ready(mode: Long) {
        session.ready()
        surface.textStatus.setText(R.string.recording_touch_record_active)
        diagnostic?.phase(DiagnosticPhase.EXECUTING)
        DiagnosticLog.record(DiagnosticEvent.OPERATION_PHASE, (diagnostic?.context?.metrics() ?: emptyMap()) + mapOf(
            DiagnosticMetric.OPERATION to DiagnosticOperation.RECORDING.code, DiagnosticMetric.MODE to mode,
            DiagnosticMetric.PHASE to DiagnosticPhase.EXECUTING.code, DiagnosticMetric.KIND to DiagnosticKind.TOUCH_STEP.code))
    }
    private fun stopInput() {
        runCatching { entryPoint.shizukuRecordingController().stop(this) }.onFailure {
            DiagnosticLog.record(DiagnosticEvent.RECORDING_FAILED, failure = it)
        }
        runCatching { entryPoint.recordingInput().stop(this) }.onFailure {
            DiagnosticLog.record(DiagnosticEvent.RECORDING_FAILED, failure = it)
        }
        passive = false
        accessibilityInput = false
        menuSequence = false
        filter.reset()
    }
    private fun onRecordingMotionEvent(event: MotionEvent) {
        if (session.state != SingleTouchRecordingSession.State.RECORDING ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            menuSequence = getMenuScreenBounds().contains(event.rawX.toInt(), event.rawY.toInt())
        }
        if (menuSequence) {
            // Passive capture also observes controls delivered normally by Android; don't dispatch twice.
            if (!passive) {
                val location = IntArray(2).also(views.root::getLocationOnScreen)
                MotionEvent.obtain(event).also { copy ->
                    try {
                        copy.setLocation(event.rawX - location[0], event.rawY - location[1])
                        views.root.dispatchTouchEvent(copy)
                    } finally { copy.recycle() }
                }
            }
            return
        }
        fun accept(frame: TouchFrame) {
            val clean = filter.filter(frame) { pointer ->
                getMenuScreenBounds().contains(pointer.x.toInt(), pointer.y.toInt())
            } ?: return
            session.accept(clean)?.let(::finishCapture)
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE) for (i in 0 until event.historySize) accept(event.touchFrame(i, absolute = true))
        accept(event.touchFrame(absolute = true))
        if (session.rejected) {
            diagnostic?.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
            stopInput()
            prepare()
            Toast.makeText(context, com.xm.zidonghua.feature.smart.config.R.string.recording_touch_invalid, Toast.LENGTH_LONG).show()
        }
    }
    private fun finishCapture(gesture: TouchGesture) {
        val needsReplay = !passive
        // Return from the input callback before changing windows or injecting touch events.
        surface.root.post {
            if (session.state != SingleTouchRecordingSession.State.FINISHING || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@post
            replayJob = lifecycleScope.launch(DiagnosticContextElement(diagnostic?.context ?: DiagnosticLog.context)) {
                stopInput()
                try {
                    if (needsReplay) {
                        diagnostic?.phase(DiagnosticPhase.WAITING_FOR_CALLBACK)
                        setOverlayViewTouchable(false)
                        surface.gestureRecordView.visibility = View.INVISIBLE
                        setMenuTouchable(false)
                        surface.textStatus.setText(R.string.recording_touch_record_replaying)
                        awaitRecorderInputFrames()
                        if (!entryPoint.androidActionExecutor().dispatchTouchGesture(gesture)) {
                            diagnostic?.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SYSTEM_REJECTED)
                            prepare()
                            Toast.makeText(context, R.string.recording_touch_record_replay_failed, Toast.LENGTH_LONG).show()
                            return@launch
                        }
                    }
                    DiagnosticLog.traceSync(DiagnosticOperation.RECORDING_CAPTURE,
                        mapOf(DiagnosticMetric.KIND to DiagnosticKind.TOUCH_STEP.code), sampled = false) { }
                    accepted = true
                    // Pop first in one transaction: the destination must not briefly resume recording.
                    backAndThen { onRecorded(gesture) }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    diagnostic?.finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, failure)
                    prepare()
                    Toast.makeText(context, R.string.recording_touch_record_replay_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    override fun onKeyEvent(keyEvent: KeyEvent): Boolean {
        if (!keyEvent.isStopScenarioKey()) return false
        if (keyEvent.action == KeyEvent.ACTION_UP) back()
        return true
    }
}
