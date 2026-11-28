/*
 * Copyright (C) 2025 Kevin Buzeau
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
package com.xm.zidonghua.feature.smart.config.ui.mainmenu

import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason

import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

import android.content.Context

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.feature.help.TipsRepository
import com.xm.zidonghua.feature.help.Tip
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.core.processing.domain.model.DetectionState
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.alphabet.AreRequiredAlphabetModelsInstalledUseCase

import com.xm.zidonghua.core.domain.model.event.requiresScreenCapture
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import javax.inject.Inject

/** View model for the [MainMenu]. */
class MainMenuModel @Inject constructor(
    private val smartProcessingRepository: SmartProcessingRepository,
    private val editionRepository: EditionRepository,
    private val scenarioRepository: com.xm.zidonghua.core.domain.IRepository,
    private val tipsRepository: TipsRepository,
    areRequiredAlphabetModelsInstalledUseCase: AreRequiredAlphabetModelsInstalledUseCase,
) : ViewModel() {

    private val scenarioDbId: StateFlow<Long?> = smartProcessingRepository.scenarioId
        .map { it?.databaseId }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    val shouldShowStopWithVolumeDownTip: StateFlow<Boolean> = tipsRepository
        .shouldShowTip(Tip.STOP_WITH_VOLUME_DOWN)
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** The current of the detection. */
    val detectionState: StateFlow<UiState> = smartProcessingRepository.detectionState
        .map { when (it) {
            DetectionState.STARTING -> UiState.Starting
            DetectionState.DETECTING -> UiState.Detecting
            else -> UiState.Idle
        } }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            UiState.Idle,
        )

    val isMediaProjectionStarted: StateFlow<Boolean> = smartProcessingRepository.isScreenCaptureStarted
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val requiresCapture: StateFlow<Boolean> = scenarioDbId.flatMapLatest { id ->
        if (id == null) flowOf(false) else scenarioRepository.getRulesFlow(id).map { it.requiresScreenCapture() }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val captureRequirementSatisfied: Flow<Boolean> = combine(requiresCapture, isMediaProjectionStarted) { required, started ->
        !required || started
    }

    /** The condition being configured by the user. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val allModelsInstalled: StateFlow<Boolean> = scenarioDbId
        .flatMapLatest { identifier ->
            identifier?.let { dbId -> areRequiredAlphabetModelsInstalledUseCase(dbId) } ?: flowOf(true)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Tells if the scenario can be started. Edited scenario must be synchronized and engine should allow it. */
    val isStartButtonEnabled: Flow<Boolean> = combine(
        smartProcessingRepository.canStartDetection,
        editionRepository.isEditionSynchronized,
        requiresCapture,
        isMediaProjectionStarted,
        detectionState,
    ) { canStartDetection, isSynchronized, requiresCapture, isProjectionStarted, state ->
        state != UiState.Idle || ((canStartDetection || (requiresCapture && !isProjectionStarted)) && isSynchronized)
    }

    /** Tells if the detector can't work due to a native library load error. */
    val nativeLibError: Flow<Boolean> = smartProcessingRepository.detectionState
        .map { it == DetectionState.ERROR_NO_NATIVE_LIB }
        .distinctUntilChanged()

    /** Tells if the device's GPU driver can't expose screen capture buffers for CPU access. */
    val screenCaptureError: Flow<Boolean> = smartProcessingRepository.detectionState
        .map { it == DetectionState.ERROR_SCREEN_IMAGE_CAPTURE_FAILED }
        .distinctUntilChanged()

    fun clearExecutionError() = smartProcessingRepository.clearExecutionError()

    val executionError: Flow<DiagnosticReason?> = smartProcessingRepository.executionError
        .distinctUntilChanged()

    /** Start/Stop the detection. */
    fun setStartPresentation(owner: Any, awaitReady: (suspend () -> Boolean)?) =
        smartProcessingRepository.setStartPresentation(owner, awaitReady)

    fun toggleDetection(context: Context) {
        when (detectionState.value) {
            UiState.Detecting, UiState.Starting -> stopDetection()
            UiState.Idle -> startDetection(context)
        }
    }

    /** Stop the detection. Returns true if it was started, false if not. */
    fun stopDetection(): Boolean {
        if (detectionState.value == UiState.Idle) return false

        smartProcessingRepository.stopDetection()
        return true
    }

    private fun startDetection(context: Context) {
        viewModelScope.launch {
            smartProcessingRepository.startDetection(
                context = context,
            )
        }
    }

    fun startScenarioEdition(onFailure: () -> Unit = {}, onEditionStarted: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val scenarioDatabaseId = scenarioDbId.filterNotNull().first()
            val started = editionRepository.startEdition(scenarioDatabaseId)
            withContext(Dispatchers.Main) { if (started) onEditionStarted() else onFailure() }
        }
    }

    fun getDebugRules(): List<RuleEvent> = editionRepository.editionState.getAllEditedEvents()
        .filter { it.isComplete() }

    /** Save the configured scenario in the database. */
    suspend fun saveScenarioChanges(): Boolean = withContext(Dispatchers.IO) { editionRepository.saveEditions() }

    /** Cancel all changes made by the user. */
    fun cancelScenarioChanges() {
        viewModelScope.launch(Dispatchers.IO) {
            editionRepository.stopEdition()
        }
    }

    fun shouldDownloadModels(): Boolean =
        !allModelsInstalled.value

    fun shouldRestartMediaProjection(): Boolean =
        requiresCapture.value && !isMediaProjectionStarted.value

    fun shouldShowStopVolumeDownTipDialog(): Boolean =
        detectionState.value == UiState.Idle && shouldShowStopWithVolumeDownTip.value

}

sealed class UiState {
    data object Starting: UiState()
    data object Detecting: UiState()
    data object Idle: UiState()
}
