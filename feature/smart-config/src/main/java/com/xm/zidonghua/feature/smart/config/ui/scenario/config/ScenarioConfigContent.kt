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
package com.xm.zidonghua.feature.smart.config.ui.scenario.config

import com.xm.zidonghua.core.ui.validation.validationError
import com.xm.zidonghua.core.ui.validation.setRequiredField
import com.xm.zidonghua.core.ui.bindings.fields.setError

import android.view.View
import com.xm.zidonghua.core.ui.bindings.fields.setupExecutionCount
import com.xm.zidonghua.core.ui.bindings.fields.updateExecutionCount
import android.content.Context
import android.text.InputFilter
import android.text.InputFilter.LengthFilter
import android.text.InputType
import android.view.LayoutInflater
import android.view.ViewGroup

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialogContent
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.viewModels
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.bindings.dropdown.setSelectedItem
import com.xm.zidonghua.core.ui.bindings.fields.setChecked
import com.xm.zidonghua.core.ui.bindings.fields.setDescription
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.core.ui.bindings.fields.setupDescriptions
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.utils.NumberInputFilter
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.ContentScenarioConfigBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.toNaturalDisplayString
import com.google.android.material.textfield.TextInputLayout

import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class ScenarioConfigContent(appContext: Context) : NavBarDialogContent(appContext) {

    /** View model for this content. */
    private val viewModel: ScenarioConfigViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { scenarioConfigViewModel() },
    )

    private lateinit var viewBinding: ContentScenarioConfigBinding

    override fun onCreateView(container: ViewGroup): ViewGroup {
        viewBinding = ContentScenarioConfigBinding.inflate(LayoutInflater.from(context), container, false).apply {
            buttonAdvancedOptions.setOnClickListener {
                if (viewModel.advancedExpanded) advancedOptionsContent.findFocus()?.clearFocus()
                viewModel.advancedExpanded = !viewModel.advancedExpanded
                updateAdvancedExpansion()
            }
            fieldExecutionCount.setupExecutionCount(R.string.scene_execution_count,
                onCount = viewModel::setExecutionCount, onInfinite = viewModel::toggleInfiniteExecution)
            dialogController.hideSoftInputOnFocusLoss(fieldExecutionCount.textField)
            fieldMaxDuration.setupExecutionCount(R.string.execution_max_duration,
                onCount = viewModel::setMaxDuration, onInfinite = viewModel::toggleInfiniteDuration)
            dialogController.hideSoftInputOnFocusLoss(fieldMaxDuration.textField)
            fieldScenarioName.apply {
                setLabel(R.string.input_field_label_scenario_name)
                setOnTextChangedListener { viewModel.setScenarioName(it.toString()) }
                textField.filters = arrayOf<InputFilter>(
                    LengthFilter(context.resources.getInteger(R.integer.name_max_length))
                )
            }
            dialogController.hideSoftInputOnFocusLoss(fieldScenarioName.textField)

            fieldAntiDetection.apply {
                setTitle(context.resources.getString(R.string.scenario_randomization_default))
                setupDescriptions(
                    listOf(
                        context.getString(R.string.scenario_randomization_default_off),
                        context.getString(R.string.scenario_randomization_default_on),
                    )
                )
                setOnClickListener(viewModel::toggleRandomization)
            }

            fieldKeepScreenOn.apply {
                setTitle(context.resources.getString(R.string.field_scenario_keep_screen_on_title))
                setupDescriptions(
                    listOf(
                        context.getString(R.string.field_scenario_keep_screen_on_disabled),
                        context.getString(R.string.field_scenario_keep_screen_on_enabled),
                    )
                )
                setOnClickListener(viewModel::toggleKeepScreenOn)
            }

            fieldLimitFps.apply {
                setTitle(context.getString(R.string.field_scenario_fps_limit_title))
                setDescription(context.getString(R.string.field_scenario_fps_limit_desc))
                setOnClickListener(viewModel::toggleFpsLimiter)
            }

            editFpsLimit.apply {
                textLayout.endIconMode = TextInputLayout.END_ICON_NONE
                setLabel(R.string.field_scenario_fps_rate_label)
                setOnTextChangedListener { viewModel.setComputeRateInput(it.toString()) }
            }
            dialogController.hideSoftInputOnFocusLoss(editFpsLimit.textField)

            fpsTimeUnitField.setItems(
                label = context.getString(R.string.field_scenario_fps_rate_unit_label),
                items = allComputeRateUnitDropdownItems(),
                onItemSelected = { editFpsLimit.textField.clearFocus(); viewModel.setComputeRateUnit(it) },
            )

            textSpeed.setOnClickListener { viewModel.decreaseDetectionQuality() }
            textPrecision.setOnClickListener { viewModel.increaseDetectionQuality() }
            seekbarResolution.addOnChangeListener { _, value, fromUser ->
                if (fromUser) viewModel.setDetectionQuality(value.roundToInt())
            }
        }

        updateAdvancedExpansion()
        return viewBinding.root
    }

    override fun onViewCreated() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::updateUiState)}
                launch { viewModel.hasVisualConditions.collect { visual ->
                    hasVisualConditions = visual
                    viewBinding.detectionQualityCard.visibility = if (visual) View.VISIBLE else View.GONE
                    viewBinding.resolutionUnavailable.visibility = if (visual) View.GONE else View.VISIBLE
                    updateAdvancedSummary()
                } }
            }
        }
    }

    private var lastUiState: ScenarioConfigUiState? = null
    private var hasVisualConditions = false

    private fun updateAdvancedExpansion() = viewBinding.apply {
        advancedOptionsContent.visibility = if (viewModel.advancedExpanded) View.VISIBLE else View.GONE
        advancedSummary.visibility = if (viewModel.advancedExpanded) View.GONE else View.VISIBLE
        buttonAdvancedOptions.setIconResource(if (viewModel.advancedExpanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
    }

    private fun updateAdvancedSummary() {
        val state = lastUiState ?: return
        val parts = buildList {
            if (state.randomizeChecked) add(context.getString(R.string.scenario_randomization_default))
            if (state.computeRateState.isEnabled) {
                val rate = state.computeRateState
                add(if (rate.isError) context.getString(R.string.config_rate_error, rate.maxValue.toNaturalDisplayString())
                    else context.getString(R.string.config_rate_summary, rate.value.toNaturalDisplayString(), context.getString(rate.unit.title)))
            }
            if (hasVisualConditions) add(state.qualityUiState.displayText)
        }
        viewBinding.advancedSummary.text = parts.joinToString(" · ").ifEmpty { context.getString(R.string.config_advanced_defaults) }
    }

    private fun updateUiState(uiState: ScenarioConfigUiState?) {
        uiState ?: return
        lastUiState = uiState

        viewBinding.apply {
            fieldExecutionCount.updateExecutionCount(uiState.executionCount, uiState.isExecutionInfinite)
            fieldMaxDuration.updateExecutionCount(uiState.maxDurationMin, uiState.isDurationInfinite, max = 1440)
            fieldScenarioName.setText(uiState.name)
            fieldScenarioName.setError(uiState.name.isBlank())

            fieldAntiDetection.setChecked(uiState.randomizeChecked)
            fieldAntiDetection.setDescription(if (uiState.randomizeChecked) 1 else 0)

            fieldKeepScreenOn.setChecked(uiState.keepScreenOnChecked)
            fieldKeepScreenOn.setDescription(if (uiState.keepScreenOnChecked) 1 else 0)
        }

        updateQuality(uiState.qualityUiState)
        updateComputeRate(uiState.computeRateState)
        if (uiState.computeRateState.isEnabled && uiState.computeRateState.isError) {
            viewModel.advancedExpanded = true
            updateAdvancedExpansion()
        }
        updateAdvancedSummary()
    }

    private fun updateComputeRate(state: ComputeRateLimitUiState) {
        viewBinding.apply {
            fieldLimitFps.setChecked(state.isEnabled)
            val inputVisibility = if (state.isEnabled) View.VISIBLE else View.GONE
            editFpsLimit.root.visibility = inputVisibility
            fpsTimeUnitField.root.visibility = inputVisibility
            textSeparator.visibility = inputVisibility

            editFpsLimit.textLayout.isEnabled = state.isEnabled
            editFpsLimit.textLayout.setRequiredField(state.isEnabled)
            if (state.isEnabled) {
                editFpsLimit.textField.filters = arrayOf(NumberInputFilter(Double::class))
                editFpsLimit.setText(
                    text = state.input ?: if (state.isError) "" else state.value.toNaturalDisplayString(),
                    type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                )
            } else {
                editFpsLimit.textField.filters = emptyArray<InputFilter>()
                editFpsLimit.setText(context.getString(R.string.field_scenario_fps_limit_disable_rate))
            }

            editFpsLimit.textLayout.validationError = if (state.isEnabled && state.isError)
                context.getString(R.string.config_rate_error, state.maxValue.toNaturalDisplayString()) else null
            fpsTimeUnitField.textLayout.isEnabled = state.isEnabled
            fpsTimeUnitField.setSelectedItem(state.unit)
        }
    }

    private fun updateQuality(quality: DetectionQualityUiState) {
        viewBinding.apply {
            textQualityValue.text = quality.displayText
            detectionQualityTitle.setText(if (quality.isEditable) R.string.config_image_search_quality else R.string.config_native_ocr_quality)
            seekbarResolution.visibility = if (quality.isEditable) View.VISIBLE else View.GONE
            textSpeed.visibility = if (quality.isEditable) View.VISIBLE else View.GONE
            textPrecision.visibility = if (quality.isEditable) View.VISIBLE else View.GONE
            textQualityValue.parent.let { (it as View).visibility = if (quality.isEditable) View.VISIBLE else View.GONE }
            dividerResolution.visibility = if (quality.isEditable) View.VISIBLE else View.GONE
            detectionResolutionDescription.setText(if (quality.isEditable) R.string.config_source_pixels_description else R.string.config_native_pixels_description)
            seekbarResolution.isEnabled = quality.isEditable
            textSpeed.isEnabled = quality.isEditable
            textPrecision.isEnabled = quality.isEditable

            val isNotInitialized = seekbarResolution.value == 0f
            seekbarResolution.value = quality.qualityValue

            if (isNotInitialized && quality.min < quality.max) {
                seekbarResolution.valueFrom = quality.min
                seekbarResolution.valueTo = quality.max
            }
        }
    }
}
