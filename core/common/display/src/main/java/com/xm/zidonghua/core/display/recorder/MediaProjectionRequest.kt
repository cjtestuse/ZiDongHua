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
package com.xm.zidonghua.core.display.recorder

import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.util.Log
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.xm.zidonghua.core.base.diagnostics.*


/**
 * Handles the request for MediaProjection.
 * Basically a wrapper over [ActivityResult] API dedicated to the Media Projection request.
 *
 * - First [registerForActivityResult] should be called in the onCreate method of your [ActivityResultCaller].
 * - Register stable callbacks again after Activity recreation; only launch a new request for a new user operation.
 * - Then call [showMediaProjectionWarning] to display the projection dialog.
 */
class MediaProjectionRequest {
     private var diagnosticRequest = 0L

     private lateinit var resultLauncher: ActivityResultLauncher<Intent>

     private var successListener: ((resultCode: Int, data: Intent) -> Unit)? = null
     private var failureListener: (() -> Unit)? = null

     fun registerForActivityResult(
          resultCaller: ActivityResultCaller,
          onSuccess: (Int, Intent) -> Unit,
          onFailure: () -> Unit,
     ) {
          // Bind callbacks on every Activity instance, before restored results are delivered.
          successListener = onSuccess
          failureListener = onFailure
          val contract = ActivityResultContracts.StartActivityForResult()
          resultLauncher = resultCaller.registerForActivityResult(contract) { result -> onResult(result) }
     }

     fun showMediaProjectionWarning(
          context: Context,
          forceEntireScreen: Boolean,
          onError: () -> Unit,
     ) {
          diagnosticRequest = DiagnosticLog.nextId()
          DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.TRACE to diagnosticRequest,
               DiagnosticMetric.OPERATION to DiagnosticOperation.PROJECTION.code, DiagnosticMetric.PHASE to 1L))
          val projectionManager = ContextCompat
               .getSystemService(context, MediaProjectionManager::class.java) ?: run {
                    DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.TRACE to diagnosticRequest,
                         DiagnosticMetric.OPERATION to DiagnosticOperation.PROJECTION.code, DiagnosticMetric.OUTCOME to DiagnosticOutcome.REJECTED.code,
                         DiagnosticMetric.REASON to DiagnosticReason.SERVICE_UNAVAILABLE.code))
                    onError()
                    return
               }

          // The component name defined in com.android.internal.R.string.config_mediaProjectionPermissionDialogComponent
          // specifying the dialog to start to request the permission is invalid on some devices (Chinese Honor6X Android 10).
          // There is nothing to do in those cases, the app can't be used.
          try {
               Log.i(TAG, "Requesting MediaProjection")
               resultLauncher.launch(projectionManager.createScreenCaptureIntentCompat(forceEntireScreen))
          } catch (ex: Exception) {
               DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.TRACE to diagnosticRequest,
                    DiagnosticMetric.OPERATION to DiagnosticOperation.PROJECTION.code, DiagnosticMetric.OUTCOME to DiagnosticOutcome.FAILED.code), ex)
               Log.e(TAG, "Can't start projection permission screen: ${ex.javaClass.simpleName}")
               onError()
          }
     }

     private fun onResult(result: ActivityResult) {
          val projectionIntent = result.data
          DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(DiagnosticMetric.TRACE to diagnosticRequest,
               DiagnosticMetric.OPERATION to DiagnosticOperation.PROJECTION.code, DiagnosticMetric.PHASE to 2L,
               DiagnosticMetric.OUTCOME to if (result.resultCode == RESULT_OK && projectionIntent != null)
                    DiagnosticOutcome.COMPLETED.code else DiagnosticOutcome.CANCELLED.code))
          if (result.resultCode == RESULT_OK && projectionIntent != null) {
               successListener?.invoke(result.resultCode, projectionIntent)
          } else {
               failureListener?.invoke()
          }

     }

     private fun MediaProjectionManager.createScreenCaptureIntentCompat(forceEntireScreen: Boolean): Intent =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && forceEntireScreen)
               createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
          else createScreenCaptureIntent()

}

private const val TAG = "MediaProjectionRequest"
