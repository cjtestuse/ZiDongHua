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

import com.xm.zidonghua.core.domain.model.event.requiresScreenCapture
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.common.permissions.PermissionsController
import com.xm.zidonghua.core.common.permissions.model.PermissionAccessibilityService
import com.xm.zidonghua.core.common.permissions.model.PermissionOverlay
import com.xm.zidonghua.core.common.permissions.model.PermissionPostNotification
import com.xm.zidonghua.core.settings.domain.SettingsRepository
import com.xm.zidonghua.feature.qstile.domain.QSTileRepository

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject


@HiltViewModel
class QSTileLauncherViewModel @Inject constructor(
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    private val qsTileRepository: QSTileRepository,
    private val permissionController: PermissionsController,
    private val smartRepository: IRepository,
    private val settingsRepository: SettingsRepository,
    private val appComponentsProvider: AppComponentsProvider,
) : ViewModel() {

    private var permissionWaitJob: Job? = null

    fun startPermissionFlowIfNeeded(
        activity: AppCompatActivity,
        onAllGranted: () -> Unit,
        onMandatoryDenied: () -> Unit,
        onServiceUnavailable: () -> Unit,
    ) {
        permissionWaitJob?.cancel()
        permissionController.startPermissionsUiFlow(
            activity = activity,
            permissions = listOf(
                PermissionOverlay(),
                PermissionAccessibilityService(
                    componentName = appComponentsProvider.automationServiceComponentName,
                    isServiceRunning = { qsTileRepository.isAccessibilityServiceStarted() },
                ),
                PermissionPostNotification(optional = true),
            ),
            onAllGranted = {
                permissionWaitJob = viewModelScope.launch {
                    if (awaitAccessibilityServiceReady()) onAllGranted()
                    else onServiceUnavailable()
                }
            },
            onMandatoryDenied = onMandatoryDenied,
        )
    }

    suspend fun requiresScreenCapture(scenarioId: Long): Boolean = withContext(ioDispatcher) {
        smartRepository.getRules(scenarioId).requiresScreenCapture()
    }

    suspend fun startSmartScenario(resultCode: Int, data: Intent?, scenarioId: Long): Boolean {
        if (!awaitAccessibilityServiceReady()) return false
        val scenario = withContext(ioDispatcher) { smartRepository.getScenario(scenarioId) } ?: return false
        return withContext(Dispatchers.Main.immediate) {
            if (!qsTileRepository.isAccessibilityServiceStarted()) false
            else {
                qsTileRepository.startSmartScenario(resultCode, data, scenario)
                true
            }
        }
    }



    internal suspend fun awaitAccessibilityServiceReady(): Boolean = withTimeoutOrNull(3_000) {
        while (!qsTileRepository.isAccessibilityServiceStarted()) delay(100)
        true
    } ?: false

    fun isEntireScreenCaptureForced(): Boolean =
        settingsRepository.isEntireScreenCaptureForced()
}
