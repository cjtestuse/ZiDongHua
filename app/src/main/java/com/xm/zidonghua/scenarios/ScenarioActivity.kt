/*
 * Copyright (C) 2023 Kevin Buzeau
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
package com.xm.zidonghua.scenarios

import android.content.Intent
import android.content.ActivityNotFoundException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.xm.zidonghua.core.ui.typography.InterfaceDisplayActivity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.legal.ConsentStore
import com.xm.zidonghua.legal.createStartupConsentDialog

import com.xm.zidonghua.R
import com.xm.zidonghua.scenarios.list.ScenarioListFragment
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.xm.zidonghua.core.display.recorder.MediaProjectionRequest
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.ui.errors.createNoMediaProjectionDialog
import com.xm.zidonghua.scenarios.viewmodel.ScenarioViewModel

import dagger.hilt.android.AndroidEntryPoint

/**
 * Entry point activity for the application.
 * Shown when the user clicks on the launcher icon for the application, this activity will displays the list of
 * available scenarios, if any.
 */
@AndroidEntryPoint
class ScenarioActivity : InterfaceDisplayActivity(), ScenarioListFragment.Listener {

    /** ViewModel providing the click scenarios data to the UI. */
    private val scenarioViewModel: ScenarioViewModel by viewModels()

    /** The result launcher for the projection permission dialog. */
    private val mediaProjectionRequest: MediaProjectionRequest = MediaProjectionRequest()

    /** Kept across the system settings round trip, including activity recreation. */
    private var requestedScenarioId: Long? = null
    private var openingScenario = false
    private var accessibilityRecoveryDialog: AlertDialog? = null
    private var consentDialog: AlertDialog? = null
    private val accessibilitySettingsRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (requestedScenarioId != null) onMandatoryPermissionsGranted()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (!com.xm.zidonghua.recovery.StartupReadiness.ready.value) {
            super.onCreate(null)
            startActivity(Intent(this, com.xm.zidonghua.recovery.StartupGateActivity::class.java))
            finish()
            return
        }
        enableEdgeToEdge()
        val consentStore = ConsentStore(this)
        val hasConsent = consentStore.hasAcceptedCurrentVersion()
        // A revised agreement must not restore a previously saved, interactive scene list.
        super.onCreate(if (hasConsent) savedInstanceState else null)
        if (hasConsent && savedInstanceState?.containsKey(REQUESTED_SCENARIO) == true) {
            requestedScenarioId = savedInstanceState.getLong(REQUESTED_SCENARIO)
            openingScenario = true
        }
        // Opening or recreating the main screen must not end the service-owned session.
        mediaProjectionRequest.registerForActivityResult(this,
            onSuccess = ::onProjectionGranted,
            onFailure = ::showProjectionDeniedToast,
        )

        if (hasConsent) {
            setContentView(R.layout.activity_scenario)
            if (requestedScenarioId != null && savedInstanceState?.getBoolean(RECOVERY_VISIBLE) == true) {
                showAccessibilityRecovery()
            }
        } else {
            setContentView(R.layout.activity_consent)
            consentDialog = createStartupConsentDialog {
                consentStore.acceptCurrentVersion()
                setContentView(R.layout.activity_scenario)
            }.also { it.show() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing) scenarioViewModel.recordAccessibilityState(this)
    }

    override fun onDestroy() {
        consentDialog?.dismiss()
        consentDialog = null
        accessibilityRecoveryDialog?.dismiss()
        accessibilityRecoveryDialog = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        requestedScenarioId?.let { outState.putLong(REQUESTED_SCENARIO, it) }
        outState.putBoolean(RECOVERY_VISIBLE, accessibilityRecoveryDialog?.isShowing == true)
        super.onSaveInstanceState(outState)
    }

    override fun configureScenario(item: ScenarioListUiState.Item.ScenarioItem) {
        if (!ConsentStore(this).hasAcceptedCurrentVersion()) return
        if (openingScenario || accessibilityRecoveryDialog?.isShowing == true) return
        requestedScenarioId = item.scenarioId
        openingScenario = true

        scenarioViewModel.startPermissionFlowIfNeeded(
            activity = this,
            onAllGranted = ::onMandatoryPermissionsGranted,
            onMandatoryDenied = { openingScenario = false; requestedScenarioId = null },
        )
    }

    private fun onMandatoryPermissionsGranted() {
        val id = requestedScenarioId ?: return
        openingScenario = true
        lifecycleScope.launch {
            if (!scenarioViewModel.awaitAccessibilityServiceReady()) {
                showAccessibilityRecovery()
                return@launch
            }
            val scenario = scenarioViewModel.getSmartScenario(id)
            if (scenario == null) {
                openingScenario = false
                requestedScenarioId = null
                return@launch
            }
            if (!scenarioViewModel.requiresScreenCapture(id)) {
                startSmartScenario(RESULT_CANCELED, null, scenario)
            } else {
                mediaProjectionRequest.showMediaProjectionWarning(
                    context = this@ScenarioActivity,
                    forceEntireScreen = scenarioViewModel.isEntireScreenCaptureForced(),
                    onError = { showUnsupportedDeviceDialog() },
                )
            }
        }
    }

    private fun onProjectionGranted(resultCode: Int, data: Intent) {
        val id = requestedScenarioId ?: return
        lifecycleScope.launch {
            val scenario = scenarioViewModel.getSmartScenario(id)
            if (scenario == null) {
                openingScenario = false
                requestedScenarioId = null
            } else startSmartScenario(resultCode, data, scenario)
        }
    }

    private fun showAccessibilityRecovery() {
        openingScenario = false
        if (isFinishing || isDestroyed || accessibilityRecoveryDialog?.isShowing == true) return
        accessibilityRecoveryDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accessibility_recovery_title)
            .setMessage(R.string.accessibility_recovery_message)
            .setPositiveButton(R.string.accessibility_recovery_settings) { _, _ ->
                openingScenario = true
                try {
                    accessibilitySettingsRequest.launch(scenarioViewModel.accessibilitySettingsIntent())
                } catch (_: ActivityNotFoundException) {
                    openingScenario = false
                    Toast.makeText(this, R.string.accessibility_settings_unavailable, Toast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton(R.string.accessibility_recovery_retry) { dialog, _ ->
                dialog.dismiss()
                onMandatoryPermissionsGranted()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> requestedScenarioId = null }
            .setOnCancelListener { requestedScenarioId = null }
            .show()
    }

    /**
     * Some devices messes up too much with Android.
     * Display a dialog in those cases and stop the application.
     */
    private fun showUnsupportedDeviceDialog() {
        openingScenario = false
        requestedScenarioId = null
        createNoMediaProjectionDialog { finish() }.show()
    }

    private fun startSmartScenario(resultCode: Int, data: Intent?, scenario: Scenario) {
        lifecycleScope.launch {
            if (!scenarioViewModel.awaitAccessibilityServiceReady()) {
                showAccessibilityRecovery()
                return@launch
            }
            handleScenarioStartResult(scenarioViewModel.loadSmartScenario(
                context = this@ScenarioActivity,
                resultCode = resultCode,
                data = data,
                scenario = scenario,
                openConfiguration = true,
            ))
        }
    }

    private fun handleScenarioStartResult(result: Boolean) {
        openingScenario = false
        if (result) {
            requestedScenarioId = null
            finish()
        } else Toast.makeText(this, R.string.toast_denied_foreground_permission, Toast.LENGTH_SHORT).show()
    }

    private fun showProjectionDeniedToast() {
        requestedScenarioId = null
        openingScenario = false
        Toast.makeText(this, R.string.toast_denied_screen_sharing_permission, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val REQUESTED_SCENARIO = "requestedScenario"
        const val RECOVERY_VISIBLE = "accessibilityRecoveryVisible"
    }
}
