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
package com.xm.zidonghua.feature.qstile.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope

import com.xm.zidonghua.core.display.recorder.MediaProjectionRequest
import com.xm.zidonghua.core.ui.errors.createNoMediaProjectionDialog
import com.xm.zidonghua.feature.qstile.R

import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class QSTileLauncherActivity : AppCompatActivity() {

    companion object {

        private const val EXTRA_SCENARIO_ID =
            "com.xm.zidonghua.feature.qstile.ui.EXTRA_SCENARIO_ID"

        fun getStartIntent(context: Context, scenarioId: Long): Intent =
            Intent(context, QSTileLauncherActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_SCENARIO_ID, scenarioId)
    }

    private val viewModel: QSTileLauncherViewModel by viewModels()

    /** The result launcher for the projection permission dialog. */
    private val mediaProjectionRequest: MediaProjectionRequest = MediaProjectionRequest()

    private var projectionPending = false

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("projectionPending", projectionPending)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qstile_launcher)
        projectionPending = savedInstanceState?.getBoolean("projectionPending") == true

        val scenarioId = intent?.getLongExtra(EXTRA_SCENARIO_ID, -1)
        if (scenarioId == null || scenarioId == -1L) {
            Log.e(TAG, "Invalid start parameter, finish activity")
            finish()
            return
        }

        Log.i(TAG, "Start scenario from tile...")
        onCreateSmartScenarioLauncher(scenarioId)
    }



    private fun onCreateSmartScenarioLauncher(scenarioId: Long) {
        mediaProjectionRequest.registerForActivityResult(this,
            onSuccess = { resultCode, data -> projectionPending = false; startScenario(resultCode, data, scenarioId) },
            onFailure = ::showProjectionDeniedToast,
        )
        if (projectionPending) return // Do not launch another system request while its restored result is pending.

        viewModel.startPermissionFlowIfNeeded(
            activity = this,
            onMandatoryDenied = ::finish,
            onServiceUnavailable = ::showAccessibilityUnavailableToast,
            onAllGranted = { lifecycleScope.launch {
                if (viewModel.requiresScreenCapture(scenarioId)) showMediaProjectionWarning(scenarioId)
                else startScenario(RESULT_CANCELED, null, scenarioId)
            } },
        )
    }

    /** Show the media projection start warning. */
    private fun showMediaProjectionWarning(scenarioId: Long) {
        Log.i(TAG, "All permissions are granted, request media projection")

        projectionPending = true
        mediaProjectionRequest.showMediaProjectionWarning(
            context = this,
            forceEntireScreen = viewModel.isEntireScreenCaptureForced(),
            onError = { showUnsupportedDeviceDialog() },
        )
    }

    private fun startScenario(resultCode: Int, data: Intent?, scenarioId: Long) {
        lifecycleScope.launch {
            if (!viewModel.startSmartScenario(resultCode, data, scenarioId)) showScenarioStartFailedToast()
            finish()
        }
    }

    private fun showAccessibilityUnavailableToast() {
        Toast.makeText(this, R.string.toast_accessibility_not_ready, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun showScenarioStartFailedToast() {
        Toast.makeText(this, R.string.toast_qstile_start_failed, Toast.LENGTH_LONG).show()
    }

    private fun showProjectionDeniedToast() {
        projectionPending = false
        Toast.makeText(this, R.string.toast_denied_screen_sharing_permission, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun showUnsupportedDeviceDialog() {
        projectionPending = false
        createNoMediaProjectionDialog { finish() }.show()
    }
}

private const val TAG = "QSTileLauncherActivity"
