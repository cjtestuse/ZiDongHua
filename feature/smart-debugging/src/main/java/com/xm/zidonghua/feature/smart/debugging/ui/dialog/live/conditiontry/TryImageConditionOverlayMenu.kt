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

import com.xm.zidonghua.core.common.overlays.menu.MenuItemHelp
import com.xm.zidonghua.core.common.overlays.R as HelpR
import android.graphics.Point
import android.graphics.Rect
import android.util.Size
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.base.isStopScenarioKey
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.debugging.R
import com.xm.zidonghua.feature.smart.debugging.databinding.OverlayTryImageConditionMenuBinding
import com.xm.zidonghua.feature.smart.debugging.di.DebuggingViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.uistate.ScreenConditionResultUiState
import com.xm.zidonghua.feature.smart.debugging.ui.view.DebugOverlayView
import com.google.android.material.slider.Slider

import kotlinx.coroutines.launch


class TryImageConditionOverlayMenu(
    private val scenario: Scenario,
    private val imageCondition: ScreenCondition,
    private val explainResult: (com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult.Screen) -> String = { "" },
    private val onNewThresholdSelected: (Int) -> Unit,
) : OverlayMenu() {

    /** The view model for this dialog. */
    private val viewModel: TryImageConditionViewModel by viewModels(
        entryPoint = DebuggingViewModelsEntryPoint::class.java,
        creator = { tryImageConditionViewModel() },
    )

    private lateinit var viewBinding: OverlayTryImageConditionMenuBinding

    override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup {
        viewBinding = OverlayTryImageConditionMenuBinding.inflate(LayoutInflater.from(context)).apply {
            sliderThreshold.apply {
                configureThreshold(imageCondition)

                addOnChangeListener(Slider.OnChangeListener { _, sliderValue, fromUser ->
                    if (fromUser) viewModel.setThreshold(sliderValue.toInt())
                })
            }
        }

        viewBinding.titleThreshold.setText(when (imageCondition) {
            is ScreenCondition.Image, is ScreenCondition.Color -> R.string.preview_allowed_difference
            is ScreenCondition.Number -> R.string.preview_minimum_confidence
            is ScreenCondition.Text -> R.string.preview_minimum_similarity
        })
        return viewBinding.root
    }

    override fun onCreateOverlayView(): View = DebugOverlayView(context)

    override fun onStart() {
        viewBinding.sliderThreshold.isEnabled = false
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.displayResults.collect(::updateDetectionResults) }
                launch { viewModel.isPlaying.collect { viewBinding.sliderThreshold.isEnabled = it } }
                launch { viewModel.thresholdText.collect(viewBinding.valueThreshold::setText) }
            }
        }

        viewModel.startTry(context, scenario, imageCondition)
    }

    override fun onStop() {
        viewModel.stopTry()
        onNewThresholdSelected(viewModel.getSelectedThreshold())
    }

    override fun preferredMenuPosition(saved: Point, size: Size): Point {
        val config = displayConfigManager.displayConfig
        val insets = config.safeDrawingInsets
        val screen = config.sizePx
        val safe = Rect(insets.left, insets.top, screen.x - insets.right, screen.y - insets.bottom)
        val target = when (val condition = imageCondition) {
            is ScreenCondition.Image -> condition.area
            is ScreenCondition.Color -> condition.detectionArea
            is ScreenCondition.Number -> condition.detectionArea
            is ScreenCondition.Text -> condition.detectionArea
        }
        return previewMenuPosition(saved, size, safe, target)
    }

    override fun getWindowMaximumSize(backgroundView: ViewGroup): Size {
        val bgSize = super.getWindowMaximumSize(backgroundView)
        return Size(
            bgSize.width + context.resources.getDimensionPixelSize(R.dimen.overlay_debug_text_width),
            bgSize.height,
        )
    }

    override fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
        R.id.btn_back -> menuHelp(view, HelpR.string.menu_help_try_back)
        R.id.slider_threshold -> menuHelp(view, HelpR.string.menu_help_threshold, HelpR.string.menu_help_threshold_name)
        else -> super.menuItemHelp(view)
    }

    override fun onMenuItemClicked(viewId: Int) {
        when (viewId) {
            R.id.btn_back -> {
                viewModel.stopTry()
                back()
            }
        }
    }

    override fun onKeyEvent(keyEvent: KeyEvent): Boolean {
        if (!keyEvent.isStopScenarioKey()) return false

        if (keyEvent.action == KeyEvent.ACTION_DOWN) {
            viewModel.stopTry()
            back()
        }

        return true
    }

    private fun updateDetectionResults(results: ScreenConditionResultUiState?) {
        (screenOverlayView as? DebugOverlayView)?.setResults(results?.let { listOf(it) } ?: emptyList())
        viewBinding.valueResult.text = results?.resultText
        val explanation = results?.sourceResult?.let(explainResult).orEmpty()
        viewBinding.resultDescription.text = explanation
        viewBinding.resultDescription.visibility = if (explanation.isEmpty()) View.GONE else View.VISIBLE
    }
}
/** Configure before the first layout: OCR thresholds legitimately exceed the image tolerance limit. */
internal fun Slider.configureThreshold(condition: ScreenCondition) {
    valueFrom = 0f
    valueTo = condition.previewThresholdMaximum().toFloat()
    value = condition.threshold.toFloat()
}
internal fun ScreenCondition.previewThresholdMaximum(): Int = when (this) {
    is ScreenCondition.Image, is ScreenCondition.Color -> 20
    is ScreenCondition.Number, is ScreenCondition.Text -> 100
}
