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
package com.xm.zidonghua.scenarios.viewmodel

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import android.Manifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import android.content.Intent
import android.os.Build

import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.PermissionChecker
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.xm.zidonghua.core.domain.model.event.requiresScreenCapture
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.common.permissions.PermissionsController
import com.xm.zidonghua.core.common.permissions.model.PermissionAccessibilityService
import com.xm.zidonghua.core.common.permissions.model.AccessibilityServiceState
import com.xm.zidonghua.core.common.permissions.model.AccessibilityStatePhase
import com.xm.zidonghua.core.common.permissions.model.PermissionOverlay
import com.xm.zidonghua.core.common.permissions.model.PermissionPostNotification
import com.xm.zidonghua.core.common.permissions.model.accessibilitySettingsIntent
import com.xm.zidonghua.core.settings.domain.SettingsRepository

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** AndroidViewModel for create/delete/list click scenarios from an LifecycleOwner. */
@HiltViewModel
class ScenarioViewModel @Inject constructor(
    private val permissionController: PermissionsController,
    private val settingsRepository: SettingsRepository,
    private val appComponentsProvider: AppComponentsProvider,
    private val serviceConnection: LocalAccessibilityServiceConnection,
    private val smartRepository: com.xm.zidonghua.core.domain.IRepository,
) : ViewModel() {

    suspend fun getSmartScenario(id: Long): Scenario? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        smartRepository.getScenario(id)
    }

    fun isEntireScreenCaptureForced(): Boolean =
        settingsRepository.isEntireScreenCaptureForced()

    fun startPermissionFlowIfNeeded(activity: AppCompatActivity, onAllGranted: () -> Unit,
                                    onMandatoryDenied: (() -> Unit)? = null) {
        permissionController.startPermissionsUiFlow(
            activity = activity,
            permissions = listOf(
                PermissionOverlay(),
                PermissionAccessibilityService(
                    componentName = appComponentsProvider.automationServiceComponentName,
                    isServiceRunning = { serviceConnection.isServiceStarted() },
                ),
                PermissionPostNotification(optional = true),
            ),
            onAllGranted = onAllGranted,
            onMandatoryDenied = onMandatoryDenied,
        )
    }

    fun accessibilitySettingsIntent(): Intent =
        accessibilitySettingsIntent(appComponentsProvider.automationServiceComponentName)

    fun recordAccessibilityState(context: Context) {
        val application = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            AccessibilityServiceState.read(application, appComponentsProvider.automationServiceComponentName,
                serviceConnection.isServiceStarted()).record(AccessibilityStatePhase.APP_RESUMED)
        }
    }

    /**
     * Start the overlay UI and instantiates the detection objects for a given scenario.
     *
     * This requires the media projection permission code and its data intent, they both can be retrieved using the
     * results of the activity intent provided by
     * [android.media.projection.MediaProjectionManager.createScreenCaptureIntent] (this Intent shows the dialog
     * warning about screen recording privacy). Any attempt to call this method without the correct screen capture
     * intent result will leads to a crash.
     *
     * @param resultCode the result code provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param data the data intent provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param scenario the identifier of the scenario of clicks to be used for detection.
     */
    suspend fun awaitAccessibilityServiceReady(): Boolean {
        val connected = withTimeoutOrNull(3_000) {
            serviceConnection.localServiceFlow.filterNotNull().first(); true
        } ?: false
        DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(
            DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(PermissionAccessibilityService::class.java),
            DiagnosticMetric.PHASE to 3L,
            DiagnosticMetric.OUTCOME to if (connected) DiagnosticOutcome.COMPLETED.code else DiagnosticOutcome.REJECTED.code,
            DiagnosticMetric.REASON to if (connected) DiagnosticReason.NONE.code else DiagnosticReason.SERVICE_UNAVAILABLE.code,
        ))
        return connected
    }

    suspend fun requiresScreenCapture(id: Long): Boolean = withContext(Dispatchers.IO) {
        smartRepository.getRules(id)
            .requiresScreenCapture()
    }

    suspend fun loadSmartScenario(context: Context, resultCode: Int, data: Intent?, scenario: Scenario, openConfiguration: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val foregroundPermission = PermissionChecker.checkSelfPermission(context, Manifest.permission.FOREGROUND_SERVICE)
            if (foregroundPermission != PermissionChecker.PERMISSION_GRANTED) return false
        }

        val service = serviceConnection.getLocalService() ?: return false
        service.stopScenarioAndAwait()
        if (serviceConnection.getLocalService() !== service) return false
        service.startSmartScenario(resultCode, data, scenario, openConfiguration)
        return true
    }



}
