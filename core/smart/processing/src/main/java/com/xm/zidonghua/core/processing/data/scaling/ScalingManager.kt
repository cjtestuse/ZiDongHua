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
package com.xm.zidonghua.core.processing.data.scaling

import com.xm.zidonghua.core.domain.ext.allConditions
import android.graphics.Point
import android.graphics.Rect
import android.util.Log
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.model.EXACT
import com.xm.zidonghua.core.domain.model.IN_AREA
import com.xm.zidonghua.core.domain.model.WHOLE_SCREEN
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import javax.inject.Inject

class ScalingManager @Inject constructor(
    private val displayConfigManager: DisplayConfigManager,
) {

    private val conditionScalingInfo: MutableMap<Long, ScreenConditionScalingInfo> = mutableMapOf()

    internal var imageSearchResolution: Int = 0
        private set


    internal fun startScaling(quality: Double, rules: List<RuleEvent>): Point {
        // Capture, selection, color sampling and final matching must use the same pixels.
        // User quality controls image search preselection, never destructive projection scaling.
        imageSearchResolution = quality.toInt().coerceAtLeast(400)

        val scaledScreenSize = refreshScalingMetrics()
        refreshScalingData(scaledScreenSize, rules.toConditionsList())

        return scaledScreenSize
    }

    internal fun currentDisplaySize(): Point = displayConfigManager.displayConfig.sizePx

    internal fun prepareConditions(conditions: List<ScreenCondition>) {
        if (conditions.all { conditionScalingInfo[it.getValidId()]?.screenCondition == it }) return
        refreshScalingData(refreshScalingMetrics(),
            (conditionScalingInfo.values.map { it.screenCondition } + conditions).associateBy { it.getValidId() }.values.toList())
    }

    internal fun refreshScaling(): Point {
        val scaledScreenSize = refreshScalingMetrics()
        refreshScalingData(scaledScreenSize, conditionScalingInfo.values.map { it.screenCondition })

        return scaledScreenSize
    }

    internal fun stopScaling() {
        imageSearchResolution = 0

        val scaledScreenSize = refreshScalingMetrics()
        refreshScalingData(scaledScreenSize, emptyList())
    }

    internal fun getScreenConditionScalingInfo(imageCondition: ScreenCondition): ScreenConditionScalingInfo? =
        conditionScalingInfo[imageCondition.getValidId()]

    internal fun scaleUpDetectionResult(result: Point): Point =
        Point(result)


    private fun refreshScalingMetrics(): Point =
        Point(displayConfigManager.displayConfig.sizePx)

    private fun refreshScalingData(scaledScreenSize: Point, screenConditions: List<ScreenCondition>) {
        conditionScalingInfo.clear()

        val bounds = scaledScreenSize.toArea()
        screenConditions.forEach { screenCondition ->
            val requested = when (screenCondition) {
                is ScreenCondition.Image -> when (screenCondition.detectionType) {
                    EXACT -> screenCondition.area
                    IN_AREA -> screenCondition.detectionArea ?: return@forEach
                    else -> bounds
                }
                is ScreenCondition.Color -> screenCondition.detectionArea
                is ScreenCondition.Text -> screenCondition.detectionArea
                is ScreenCondition.Number -> screenCondition.detectionArea
            }
            // Invalid pixels are unavailable, not evidence that a target is absent.
            if (requested.isEmpty || !bounds.contains(requested)) return@forEach
            if (screenCondition is ScreenCondition.Image && (screenCondition.area.isEmpty ||
                    screenCondition.area.width() > requested.width() || screenCondition.area.height() > requested.height())) return@forEach
            conditionScalingInfo[screenCondition.getValidId()] = when (screenCondition) {
                is ScreenCondition.Color -> screenCondition.toColorScalingInfo(scaledScreenSize)
                is ScreenCondition.Image -> screenCondition.toImageScalingInfo(scaledScreenSize)
                is ScreenCondition.Number -> screenCondition.toNumberScalingInfo(scaledScreenSize)
                is ScreenCondition.Text -> screenCondition.toTextScalingInfo(scaledScreenSize)
            }
        }

        Log.i(TAG, "Scaling data refresh for ${screenConditions.size} conditions")
    }

    private fun ScreenCondition.Image.toImageScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Image {
        val scaledImageArea = Rect(area)
        val bounds = scaledScreenSize.toArea()

        return ScreenConditionScalingInfo.Image(
            screenCondition = this,
            imageArea = scaledImageArea,
            detectionArea = when (detectionType) {
                EXACT -> scaledImageArea.grow(bounds)
                WHOLE_SCREEN -> bounds
                IN_AREA -> detectionArea?.grow(bounds)
                    ?: throw IllegalArgumentException("Invalid IN_AREA condition, no area defined")
                else -> throw IllegalArgumentException("Unexpected detection type")
            },
        )
    }

    private fun ScreenCondition.Color.toColorScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Color =
        ScreenConditionScalingInfo.Color(
            screenCondition = this,
            detectionArea = detectionArea
                .coerceIn(bounds = scaledScreenSize.toArea())
        )

    private fun ScreenCondition.Text.toTextScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Text =
        ScreenConditionScalingInfo.Text(
            screenCondition = this,
            detectionArea = detectionArea
                .coerceIn(bounds = scaledScreenSize.toArea())
        )

    private fun ScreenCondition.Number.toNumberScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Number =
        ScreenConditionScalingInfo.Number(
            screenCondition = this,
            detectionArea = detectionArea
                .coerceIn(bounds = scaledScreenSize.toArea())
        )

    private fun List<RuleEvent>.toConditionsList(): List<ScreenCondition> =
        fold(listOf()) { acc, event -> acc + event.allConditions().filterIsInstance<ScreenCondition>() }


}

private const val TAG = "ScalingManager"
