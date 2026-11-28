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
package com.xm.zidonghua.settings

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.workarounds.isImpactedByInputBlock
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.settings.domain.SettingsRepository
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.xm.zidonghua.scenarios.groups.ScenarioGroupingRepository
import com.xm.zidonghua.scenarios.list.applyGroupNames
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject


@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val smartRepository: IRepository,
    val shizukuRecording: com.xm.zidonghua.recording.shizuku.ShizukuRecordingController,
    private val groupingRepository: ScenarioGroupingRepository,
    @ApplicationContext context: Context,
) : ViewModel() {

    private val defaultGroupName = context.getString(R.string.default_group_name)

    val isEntireScreenCaptureForced: Flow<Boolean> =
        settingsRepository.isEntireScreenCaptureForcedFlow

    val isInputWorkaroundEnabled: Flow<Boolean> =
        settingsRepository.isInputBlockWorkaroundEnabledFlow

    val shouldShowEntireScreenCapture: Flow<Boolean> =
        flowOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM)

    val shouldShowInputBlockWorkaround: Flow<Boolean> =
        flowOf(isImpactedByInputBlock())


    suspend fun getBackupCandidates(): List<ScenarioListUiState.Item.ScenarioItem> = withContext(Dispatchers.IO) {
        val smart = smartRepository.scenarioSummaries.first()
            .map { ScenarioListUiState.Item.ScenarioItem.Valid.Scene(summary = it, lastStartTimestamp = it.stats?.lastStartTimestampMs ?: 0, startCount = it.stats?.startCount ?: 0) }
        smart
            .applyGroupNames(groupingRepository.assignments.first(), defaultGroupName)
            .sortedBy { it.displayName }
    }

    fun toggleForceEntireScreenCapture() {
        settingsRepository.toggleForceEntireScreenCapture()
    }

    fun toggleInputBlockWorkaround() {
        settingsRepository.toggleInputBlockWorkaround()
    }

}
