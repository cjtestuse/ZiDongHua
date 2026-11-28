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
package com.xm.zidonghua.feature.smart.config.ui.common.starters

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.display.recorder.MediaProjectionRequest
import com.xm.zidonghua.core.ui.errors.createNoMediaProjectionDialog
import com.xm.zidonghua.feature.smart.config.R

import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class RestartMediaProjectionActivity : AppCompatActivity() {

    companion object {

        fun getStartIntent(context: Context): Intent =
            Intent(context, RestartMediaProjectionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private val viewModel: RestartMediaProjectionViewModel by viewModels()

    @Inject lateinit var overlayManager: OverlayManager

    /** The result launcher for the projection permission dialog. */
    private val mediaProjectionRequest: MediaProjectionRequest = MediaProjectionRequest()

    private var dialog: AlertDialog? = null

    private var projectionPending = false

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("projectionPending", projectionPending)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_transparent)

        mediaProjectionRequest.registerForActivityResult(this,
            onSuccess = ::restartScreenRecord,
            onFailure = ::showProjectionDeniedToast,
        )
        projectionPending = savedInstanceState?.getBoolean("projectionPending") == true
        if (projectionPending) return // The ActivityResult registry owns the request across rotation.
        projectionPending = true
        mediaProjectionRequest.showMediaProjectionWarning(
            context = this,
            forceEntireScreen = viewModel.isEntireScreenCaptureForced(),
            onError = { showUnsupportedDeviceDialog() },
        )
    }

    private fun finishActivity() {
        dialog?.dismiss()
        dialog = null

        overlayManager.navigateUp(this)
        finish()
    }

    private fun restartScreenRecord(resultCode: Int, data: Intent) {
        projectionPending = false
        Log.i(TAG, "Media projection permission granted, restart recording")
        lifecycleScope.launch {
            if (viewModel.restartScreenRecord(resultCode, data)) {
                ScreenCaptureRequests.grant(intent.getStringExtra(ScreenCaptureRequests.EXTRA_REQUEST))
                finishActivity()
            } else showProjectionDeniedToast()
        }
    }

    private fun showProjectionDeniedToast() {
        projectionPending = false
        Log.i(TAG, "Media projection permission rejected")
        Toast.makeText(this, R.string.toast_denied_screen_sharing_permission, Toast.LENGTH_SHORT).show()
        finishActivity()
    }

    private fun showUnsupportedDeviceDialog() {
        projectionPending = false
        createNoMediaProjectionDialog { finishActivity() }.show()
    }
}

private const val TAG = "RequestMediaProjectionActivity"
