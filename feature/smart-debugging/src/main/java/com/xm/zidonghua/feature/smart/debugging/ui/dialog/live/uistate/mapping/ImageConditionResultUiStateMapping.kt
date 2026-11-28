package com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.uistate.mapping

import android.graphics.Rect
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.uistate.ScreenConditionResultUiState
import com.xm.zidonghua.feature.smart.debugging.utils.formatDebugConfidenceRate

internal fun ProcessedConditionResult.Screen.toConditionUiState(): ScreenConditionResultUiState {
    val pos = position
    val dimensions = size
    val area = if (pos == null || dimensions == null || (pos.x == 0 && pos.y == 0)) Rect() else {
        val width = (condition as? ScreenCondition.Color)?.detectionArea?.width() ?: dimensions.x
        val height = (condition as? ScreenCondition.Color)?.detectionArea?.height() ?: dimensions.y
        Rect(pos.x - width / 2, pos.y - height / 2, pos.x + width / 2, pos.y + height / 2)
    }
    // Native OCR uses percentages; image/color matching uses fractions. Normalize
    // only at the UI boundary so 72% OCR confidence is not displayed as 100%.
    val fraction = when (condition) {
        is ScreenCondition.Number, is ScreenCondition.Text -> confidenceRate / 100.0
        else -> confidenceRate
    }
    return ScreenConditionResultUiState(isFulfilled, area, fraction, fraction.formatDebugConfidenceRate(), this)
}
