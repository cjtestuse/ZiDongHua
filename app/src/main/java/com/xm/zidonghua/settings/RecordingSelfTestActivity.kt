/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.settings

import com.xm.zidonghua.core.base.gesture.touchFrame
import com.xm.zidonghua.core.base.extensions.sensitiveTextClip
import android.content.ClipboardManager
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import com.xm.zidonghua.core.ui.typography.InterfaceDisplayActivity
import com.xm.zidonghua.core.ui.utils.applySafeDrawingInsets
import com.xm.zidonghua.R
import com.xm.zidonghua.databinding.ActivityRecordingSelfTestBinding
import com.xm.zidonghua.recording.domain.RecordingInput
import com.xm.zidonghua.recording.shizuku.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class RecordingSelfTestActivity : InterfaceDisplayActivity() {
    @Inject lateinit var controller: ShizukuRecordingController
    @Inject lateinit var ordinaryInput: RecordingInput
    private lateinit var binding: ActivityRecordingSelfTestBinding
    private val handler = Handler(Looper.getMainLooper())
    private var test: RecordingSelfTest? = null
    private var ready = false
    private var passed = false
    private var resumed = false
    private var errorMessage: Int? = null
    private var diagnosticReason = ""
    private var rendered = ""
    private val captureTimeout = Runnable { test?.captureTimedOut(); render() }
    private val idleTimeout = Runnable { fail(R.string.shizuku_self_test_timeout, "TEST_TIMEOUT") }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (!com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(this)) { finish(); return }
        binding = ActivityRecordingSelfTestBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySafeDrawingInsets()
        setSupportActionBar(binding.topAppBar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.selfTestBoard.onSample = { sample -> test?.onLocal(sample); render() }
        binding.primaryButton.setOnClickListener {
            when {
                passed -> finish()
                errorMessage != null -> prepareCapture()
                ready -> {
                    test = binding.selfTestBoard.newTest().also { it.begin(SystemClock.uptimeMillis()) }
                    rendered = ""; resetIdleTimeout(); render()
                }
            }
        }
        binding.cancelButton.setOnClickListener { finish() }
        binding.diagnosticButton.setOnClickListener {
            val text = recordingDiagnostics(controller, diagnosticReason)
            getSystemService(ClipboardManager::class.java).setPrimaryClip(sensitiveTextClip(getString(R.string.shizuku_self_test_title), text))
            Toast.makeText(this, R.string.shizuku_diagnostics_copied, Toast.LENGTH_SHORT).show()
        }
        passed = savedInstanceState?.getBoolean("self_test_passed") == true && controller.enabled.value
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("self_test_passed", passed)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        resumed = true
        if (!passed) binding.root.post { if (resumed && !isFinishing) prepareCapture() }
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacksAndMessages(null)
        controller.stop(this)
        if (!passed && ::binding.isInitialized) { ready = false; test = null; binding.selfTestBoard.stage = SelfTestStage.READY }
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        controller.stop(this)
        if (::binding.isInitialized) binding.selfTestBoard.onSample = null
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    @Suppress("DEPRECATION")
    private fun prepareCapture() {
        if (!resumed) return
        controller.stop(this)
        handler.removeCallbacksAndMessages(null)
        ready = false; test = null; errorMessage = null; diagnosticReason = ""; rendered = ""
        render()
        if (ordinaryInput.isCapturing) { fail(R.string.shizuku_self_test_unavailable, "RECORDING_ACTIVE"); return }
        if (isInMultiWindowMode) {
            fail(R.string.shizuku_self_test_full_screen, "MULTI_WINDOW"); return
        }
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val size = Point().also(display::getRealSize)
        val accepted = controller.startSelfTest(this, size.x, size.y, display.rotation,
            onEvent = { event ->
                test?.onRecorded(SelfTestSample(event.eventTime, event.action, SelfTestPoint(event.rawX, event.rawY), event.touchFrame(absolute = true).pointers))
                render()
            },
            onStarted = { if (resumed) { ready = true; resetIdleTimeout(); render() } },
            onUnavailable = {
                if (resumed) fail(controller.failure.value?.descriptionRes() ?: controller.status.value.descriptionRes(), "CAPTURE_UNAVAILABLE")
            },
        )
        if (!accepted) fail(R.string.shizuku_self_test_unavailable, "CAPTURE_NOT_STARTED")
    }

    private fun resetIdleTimeout() {
        handler.removeCallbacks(idleTimeout)
        handler.postDelayed(idleTimeout, 60_000)
    }

    private fun fail(message: Int, reason: String) {
        if (passed || !resumed) return
        controller.stop(this)
        handler.removeCallbacksAndMessages(null)
        ready = false
        errorMessage = message
        diagnosticReason = reason
        test = null
        rendered = ""
        render()
    }

    private fun render() {
        val current = test
        if (current?.stage == SelfTestStage.FAILED && errorMessage == null) {
            fail(when (current.failure) {
                SelfTestFailure.COORDINATES -> R.string.shizuku_self_test_coordinates
                SelfTestFailure.TIMING -> R.string.shizuku_self_test_timing
                SelfTestFailure.INCOMPLETE_GESTURE -> R.string.shizuku_self_test_incomplete
                else -> R.string.shizuku_self_test_no_capture
            }, current.failure?.name ?: "NO_CAPTURE")
            return
        }
        if (current?.stage == SelfTestStage.PASSED && !passed) {
            if (!controller.completeSelfTest(this, current)) { fail(R.string.shizuku_self_test_unavailable, "ENABLE_FAILED"); return }
            passed = true
            handler.removeCallbacksAndMessages(null)
        }
        val state = "$ready/$passed/$errorMessage/${current?.stage}/${current?.waitingForCapture}/${current?.needsGestureRetry}"
        if (state == rendered) return
        val oldStage = binding.selfTestBoard.stage
        rendered = state
        handler.removeCallbacks(captureTimeout)
        if (current?.waitingForCapture == true) handler.postDelayed(captureTimeout, 2_000)
        binding.selfTestBoard.stage = if (errorMessage != null) SelfTestStage.FAILED else current?.stage ?: SelfTestStage.READY
        if (oldStage != binding.selfTestBoard.stage && !passed && errorMessage == null) resetIdleTimeout()
        val active = errorMessage == null && !passed && current != null
        val instruction = when {
            errorMessage != null -> errorMessage!!
            passed -> R.string.shizuku_self_test_passed
            !ready -> R.string.shizuku_self_test_preparing
            current?.waitingForCapture == true -> R.string.shizuku_self_test_matching
            current?.needsGestureRetry == true -> R.string.shizuku_self_test_gesture_retry
            current?.stage == SelfTestStage.TAP -> R.string.shizuku_self_test_tap
            current?.stage == SelfTestStage.SWIPE -> R.string.shizuku_self_test_swipe
            current?.stage == SelfTestStage.PINCH -> R.string.shizuku_self_test_pinch
            current?.stage == SelfTestStage.HOLD -> R.string.shizuku_self_test_hold
            else -> R.string.shizuku_self_test_ready
        }
        binding.selfTestInstruction.setText(instruction)
        binding.selfTestBoard.contentDescription = getString(instruction)
        binding.selfTestProgress.setText(when {
            passed -> R.string.shizuku_self_test_progress_done
            current?.stage == SelfTestStage.PINCH -> R.string.shizuku_self_test_progress_pinch
            current?.stage == SelfTestStage.HOLD -> R.string.shizuku_self_test_progress_hold
            current?.stage == SelfTestStage.SWIPE -> R.string.shizuku_self_test_progress_swipe
            current?.stage == SelfTestStage.TAP -> R.string.shizuku_self_test_progress_tap
            else -> R.string.shizuku_self_test_progress_ready
        })
        // Keep target geometry stable while the test button is hidden.
        binding.primaryButton.visibility = if (active) View.INVISIBLE else View.VISIBLE
        binding.primaryButton.isEnabled = ready || passed || errorMessage != null
        binding.primaryButton.setText(when {
            passed -> R.string.shizuku_self_test_done
            errorMessage != null -> R.string.shizuku_retry
            else -> R.string.shizuku_self_test_begin
        })
        binding.cancelButton.visibility = if (passed) View.GONE else View.VISIBLE
        binding.diagnosticButton.visibility = if (errorMessage != null) View.VISIBLE else View.GONE
    }
}
