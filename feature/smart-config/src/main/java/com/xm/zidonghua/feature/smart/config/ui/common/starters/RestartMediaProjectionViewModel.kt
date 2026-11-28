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

import android.content.Intent
import androidx.lifecycle.ViewModel

import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.core.settings.domain.SettingsRepository

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import javax.inject.Inject


@HiltViewModel
class RestartMediaProjectionViewModel @Inject constructor(
    @param:Dispatcher(HiltCoroutineDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
    private val smartProcessingRepository: SmartProcessingRepository,
    private val serviceConnection: com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    suspend fun restartScreenRecord(resultCode: Int, data: Intent): Boolean {
        val service = serviceConnection.getLocalService() ?: return false
        service.startSmartScreenRecord(resultCode, data)
        return kotlinx.coroutines.withTimeoutOrNull(5000) {
            smartProcessingRepository.detectionState.first { state ->
                state == com.xm.zidonghua.core.processing.domain.model.DetectionState.RECORDING ||
                    state.name.startsWith("ERROR")
            } == com.xm.zidonghua.core.processing.domain.model.DetectionState.RECORDING
        } ?: false
    }

    fun isEntireScreenCaptureForced(): Boolean =
        settingsRepository.isEntireScreenCaptureForced()
}
