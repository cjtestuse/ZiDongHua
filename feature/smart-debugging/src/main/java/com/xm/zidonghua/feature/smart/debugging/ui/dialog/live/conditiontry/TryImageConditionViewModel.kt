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
package com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.conditiontry

import android.content.Context

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.core.processing.domain.model.DetectionState
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.uistate.ScreenConditionResultUiState
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.uistate.mapping.toConditionUiState

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import com.xm.zidonghua.feature.smart.debugging.utils.formatDebugConfidenceRate
import kotlinx.coroutines.launch

import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
class TryImageConditionViewModel @Inject constructor(
    private val smartProcessingRepository: SmartProcessingRepository,
) : ViewModel() {

    val isPlaying: Flow<Boolean> = smartProcessingRepository.detectionState
        .map { state -> state == DetectionState.DETECTING }
        .distinctUntilChanged()

    private val userThreshold: MutableStateFlow<Int> = MutableStateFlow(0)
    private data class Session(val context: Context, val scenario: Scenario, val condition: ScreenCondition)
    private var session: Session? = null
    private var previewJob: kotlinx.coroutines.Job? = null

    private val detectionResult: Flow<ScreenConditionResultUiState?> = smartProcessingRepository.conditionTestResults.transformLatest { result ->
            emit(result?.result)
            // The condition-only test includes a 500 ms wait; slow recognition keeps its result visible until the next frame.
            delay(maxOf(3000L, (result?.processingDurationMs ?: 0L) + 500L))
            emit(null)
        }
        .combine(isPlaying) { results, playing -> if (playing) results else null }
        .map { results ->
            results?.toConditionUiState()
        }

    // Numeric comparisons and absent-content conditions use the detector's full verdict.
    val displayResults: Flow<ScreenConditionResultUiState?> = detectionResult

    val thresholdText: Flow<String> = userThreshold.map { (it / 100.0).formatDebugConfidenceRate() }

    fun setThreshold(newThreshold: Int) {
        val current = session
        if (newThreshold !in 0..(current?.condition?.previewThresholdMaximum() ?: 100) || newThreshold == userThreshold.value) return
        userThreshold.value = newThreshold
        if (current == null) return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(200)
            smartProcessingRepository.stopDetection()
            val ready = kotlinx.coroutines.withTimeoutOrNull(3000) {
                smartProcessingRepository.detectionState.first {
                    it == DetectionState.RECORDING || it == DetectionState.READY
                }
            }
            if (ready != null && session === current)
                smartProcessingRepository.tryScreenCondition(current.context, current.scenario,
                    current.condition.copyCondition(threshold = userThreshold.value))
        }
    }

    fun startTry(context: Context, scenario: Scenario, screenCondition: ScreenCondition) {
        previewJob?.cancel()
        val current = Session(context.applicationContext, scenario, screenCondition)
        session = current
        userThreshold.value = screenCondition.threshold
        previewJob = viewModelScope.launch {
            delay(500)
            val ready = kotlinx.coroutines.withTimeoutOrNull(5000) {
                smartProcessingRepository.detectionState.first { it == DetectionState.RECORDING || it == DetectionState.READY }
            }
            if (ready != null && session === current)
                smartProcessingRepository.tryScreenCondition(current.context, scenario, screenCondition)
        }
    }

    fun stopTry() {
        session = null
        previewJob?.cancel(); previewJob = null
        smartProcessingRepository.stopDetection()
    }

    fun getSelectedThreshold(): Int = userThreshold.value
}
