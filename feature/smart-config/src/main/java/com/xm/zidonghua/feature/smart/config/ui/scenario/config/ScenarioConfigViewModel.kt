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
package com.xm.zidonghua.feature.smart.config.ui.scenario.config

import com.xm.zidonghua.core.domain.ext.allConditions

import android.content.Context
import android.graphics.Point
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.core.processing.domain.DETECTION_QUALITY_MIN
import com.xm.zidonghua.feature.smart.config.R

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject


/** View model for the [ScenarioConfigContent]. */
class ScenarioConfigViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val displayConfigManager: DisplayConfigManager,
    private val editionRepository: EditionRepository,
) : ViewModel() {

    /** Currently configured scenario. */
    private val configuredScenario = editionRepository.editionState.scenarioState
        .mapNotNull { it.value }

    private val userComputeRateUnit: MutableStateFlow<ComputeRateUnitDropdownItem?> =
        MutableStateFlow(editionRepository.editionState.getScenario()?.getInitialComputeRateUnitItem())

    private val computeRateInput = MutableStateFlow<String?>(null)

    private var cachedComputeRate: Double = editionRepository.editionState.getScenario()?.computeRate?.takeIf { it > 0.0 } ?: FRAME_LIMIT_DEFAULT_VALUE

    val uiState: StateFlow<ScenarioConfigUiState?> = configuredScenario
        .combine(userComputeRateUnit) { scenario, userUnit ->
            scenario.toUiState(
                context = context,
                displaySize = displayConfigManager.displayConfig.sizePx,
                computeRateUnit = userUnit,
            )
        }
        .combine(computeRateInput) { state, input ->
            state.copy(computeRateState = state.computeRateState.copy(input = input))
        }
        .combine(editionRepository.editionState.editedRulesState) { state, rules ->
            if (rules.value.orEmpty().none { rule -> rule.allConditions().any { it is ScreenCondition.Image && it.detectionType != com.xm.zidonghua.core.domain.model.EXACT } }) {
                val quality = displayConfigManager.getMaxDetectionQuality().toFloat()
                val size = displayConfigManager.displayConfig.sizePx
                state.copy(qualityUiState = state.qualityUiState.copy(isEditable = false, qualityValue = quality,
                    displayText = context.getString(R.string.field_scenario_quality_resolution, quality.toInt(), minOf(size.x, size.y))))
            } else state
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)


    // Presentation state belongs to this editor session; it is never saved as scene configuration.
    var advancedExpanded = false

    val hasVisualConditions = editionRepository.editionState.editedRulesState.map { state ->
        state.value.orEmpty().any { event -> event.allConditions().any { it is com.xm.zidonghua.core.domain.model.condition.ScreenCondition } }
    }

    fun setExecutionCount(count: Int) {
        editionRepository.editionState.getScenario()?.let { scenario ->
            editionRepository.updateEditedScenario(scenario.copy(executionCount = count))
        }
    }

    fun toggleInfiniteExecution() {
        editionRepository.editionState.getScenario()?.let { scenario ->
            editionRepository.updateEditedScenario(scenario.copy(isExecutionInfinite = !scenario.isExecutionInfinite))
        }
    }

    fun setMaxDuration(minutes: Int) {
        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch { editionRepository.updateEditedScenario(scenario.copy(maxDurationMin = minutes)) }
        }
    }

    fun toggleInfiniteDuration() {
        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch { editionRepository.updateEditedScenario(scenario.copy(isDurationInfinite = !scenario.isDurationInfinite)) }
        }
    }

    /** Set a new name for the scenario. */
    fun setScenarioName(name: String) {
        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch {
                editionRepository.updateEditedScenario(scenario.copy(name = name))
            }
        }
    }

    /** Toggle the randomization value. */
    fun toggleRandomization() {
        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch {
                editionRepository.updateEditedScenario(scenario.copy(randomize = !scenario.randomize))
            }
        }
    }

    /** Toggle the randomization value. */
    fun toggleKeepScreenOn() {
        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch {
                editionRepository.updateEditedScenario(scenario.copy(keepScreenOn = !scenario.keepScreenOn))
            }
        }
    }

    fun toggleFpsLimiter() {
        computeRateInput.value = null
        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch {
                editionRepository.updateEditedScenario(
                    scenario.copy(computeRate = if (scenario.computeRate != 0.0) 0.0 else cachedComputeRate)
                )
            }
        }
    }

    fun setComputeRateUnit(unit: ComputeRateUnitDropdownItem) {
        if (userComputeRateUnit.value == unit) return
        val scenario = editionRepository.editionState.getScenario() ?: return
        val oldUnit = userComputeRateUnit.value ?: ComputeRateUnitDropdownItem.Second
        val displayed = if (oldUnit is ComputeRateUnitDropdownItem.Minute) scenario.computeRate * 60 else scenario.computeRate
        val input = computeRateInput.value ?: java.math.BigDecimal.valueOf(displayed).stripTrailingZeros().toPlainString()
        userComputeRateUnit.value = unit
        if (scenario.computeRate != 0.0) setComputeRateInput(input)
    }

    fun setComputeRateInput(value: String) {
        computeRateInput.value = value
        setComputeRate(value.toDoubleOrNull() ?: Double.NaN)
    }

    fun setComputeRate(value: Double) {
        val unit = userComputeRateUnit.value ?: ComputeRateUnitDropdownItem.Second
        val perSecond = if (unit is ComputeRateUnitDropdownItem.Minute) value / 60 else value
        val newValue = perSecond.takeIf { it.isFinite() && it > FRAME_LIMIT_MIN_VALUE && it <= FRAME_LIMIT_MAX_VALUE } ?: -1.0
        if (newValue > 0) cachedComputeRate = newValue
        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch { editionRepository.updateEditedScenario(scenario.copy(computeRate = newValue)) }
        }
    }

    /** Remove one to the detection quality */
    fun decreaseDetectionQuality() {
        editionRepository.editionState.getScenario()?.let { scenario ->
            setDetectionQuality(scenario.detectionQuality - 1)
        }
    }

    /** Add one to the detection quality */
    fun increaseDetectionQuality() {
        editionRepository.editionState.getScenario()?.let { scenario ->
            setDetectionQuality(scenario.detectionQuality + 1)
        }
    }

    /**
     * Set the detection quality for the scenario.
     * @param quality the value from the seekbar.
     */
    fun setDetectionQuality(quality: Int) {
        val maxVal = displayConfigManager.getMaxDetectionQuality()
        val newQuality = quality.coerceIn(DETECTION_QUALITY_MIN.toInt(), maxVal)

        editionRepository.editionState.getScenario()?.let { scenario ->
            viewModelScope.launch {
                editionRepository.updateEditedScenario(scenario.copy(detectionQuality = newQuality))
            }
        }
    }
}


private fun Scenario.toUiState(
    context: Context,
    displaySize: Point,
    computeRateUnit: ComputeRateUnitDropdownItem?,
): ScenarioConfigUiState =
    ScenarioConfigUiState(
        executionCount = executionCount,
        isExecutionInfinite = isExecutionInfinite,
        maxDurationMin = maxDurationMin,
        isDurationInfinite = isDurationInfinite,
        name = name,
        randomizeChecked = randomize,
        keepScreenOnChecked = keepScreenOn,
        computeRateState = toComputeRateUiState(computeRateUnit),
        qualityUiState = toDetectionQualityUiState(context, displaySize),
    )

private fun Scenario.toComputeRateUiState(userUnit: ComputeRateUnitDropdownItem?): ComputeRateLimitUiState {
    val unit = userUnit ?: ComputeRateUnitDropdownItem.Second
    return when (unit) {
        ComputeRateUnitDropdownItem.Second -> ComputeRateLimitUiState(
            isEnabled = computeRate != 0.0,
            isError = !computeRate.isFinite() || computeRate < 0.0,
            unit = unit,
            maxValue = FRAME_LIMIT_MAX_VALUE,
            value = computeRate,
        )

        ComputeRateUnitDropdownItem.Minute -> ComputeRateLimitUiState(
            isEnabled = computeRate != 0.0,
            isError = !computeRate.isFinite() || computeRate < 0.0,
            unit = unit,
            maxValue = FRAME_LIMIT_MAX_VALUE * 60.0,
            value = computeRate * 60,
        )
    }
}

private fun Scenario.toDetectionQualityUiState(context: Context, displaySize: Point): DetectionQualityUiState {
    val maxVal = maxOf(displaySize.x, displaySize.y, 1).toFloat()
    val minVal = minOf(displaySize.x, displaySize.y).toFloat()
    val quality = detectionQuality.toFloat().coerceIn(DETECTION_QUALITY_MIN.toFloat(), maxVal)

    return DetectionQualityUiState(
        displayText = context.getString(
            R.string.field_scenario_quality_resolution,
            quality.toInt(),
            (minVal * (quality / maxVal)).toInt(),
        ),
        qualityValue = quality,
        min = DETECTION_QUALITY_MIN.toFloat(),
        max = maxVal,
    )
}

private fun Scenario.getInitialComputeRateUnitItem(): ComputeRateUnitDropdownItem =
     if (computeRate == 0.0|| computeRate >= 1.0) ComputeRateUnitDropdownItem.Second
     else ComputeRateUnitDropdownItem.Minute


private fun DisplayConfigManager.getMaxDetectionQuality(): Int =
    maxOf(displayConfig.sizePx.x, displayConfig.sizePx.y, 1)

internal const val FRAME_LIMIT_DEFAULT_VALUE = 60.0
internal const val FRAME_LIMIT_MIN_VALUE = 0.0
internal const val FRAME_LIMIT_MAX_VALUE = 1000.0
