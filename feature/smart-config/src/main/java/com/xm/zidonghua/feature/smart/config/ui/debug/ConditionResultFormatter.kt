package com.xm.zidonghua.feature.smart.config.ui.debug

import android.content.Context
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.ComparisonOperation
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.processing.domain.model.ConditionEvaluationUnavailable
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import com.xm.zidonghua.feature.smart.config.R
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/** Format the facts captured by this check, without reading changing runtime state again. */
internal fun ProcessedConditionResult.debugExplanation(context: Context): String = with(context) {
    details?.unavailable?.let { reason ->
        return getString(when (reason) {
            ConditionEvaluationUnavailable.DETECTION_AREA -> R.string.condition_debug_invalid_area
            ConditionEvaluationUnavailable.REFERENCE_IMAGE -> R.string.condition_debug_missing_image
            ConditionEvaluationUnavailable.DETECTOR -> R.string.condition_debug_detector_unavailable
        })
    }
    val explanation = when (this@debugExplanation) {
        is ProcessedConditionResult.Screen -> when (val item = condition) {
            is ScreenCondition.Number -> {
                if (details == null) return getString(R.string.condition_debug_details_missing)
                val actual = details?.actualValue
                val expected = details?.expectedValue ?: (item.counterValue as? CounterOperationValue.Number)?.value
                val comparison = "${item.comparisonOperation.symbol()} ${expected.numberText(this)}"
                val confidence = getString(R.string.condition_debug_confidence,
                    confidenceRate.percentText(), item.threshold)
                when {
                    actual == null -> getString(R.string.condition_debug_number_missing, comparison) + "\n" +
                        getString(R.string.condition_debug_number_area_hint)
                    !haveBeenDetected -> getString(R.string.condition_debug_number_uncertain,
                        actual.numberText(this)) + "\n" + confidence + "\n" +
                        getString(R.string.condition_debug_recognition_hint)
                    else -> getString(if (isFulfilled) R.string.condition_debug_number_pass
                        else R.string.condition_debug_number_mismatch, actual.numberText(this), comparison) +
                        "\n" + confidence + if (isFulfilled) "" else "\n" + getString(R.string.condition_debug_number_hint)
                }
            }
            else -> {
                val shouldDetect = item.shouldBeDetected
                val title = getString(when {
                    !shouldDetect && haveBeenDetected -> R.string.condition_debug_expected_absent
                    !shouldDetect -> R.string.condition_debug_absent_pass
                    haveBeenDetected -> R.string.condition_debug_present_pass
                    else -> R.string.condition_debug_not_found
                })
                val score = if (item is ScreenCondition.Text) confidenceRate else confidenceRate * 100
                val required = if (item is ScreenCondition.Text) item.threshold else 100 - item.threshold
                title + "\n" + getString(R.string.condition_debug_match_score, score.percentText(), required) +
                    if (isFulfilled) "" else "\n" + getString(if (!shouldDetect && haveBeenDetected)
                        R.string.condition_debug_absent_hint else R.string.condition_debug_visual_hint)
            }
        }
        is ProcessedConditionResult.Trigger -> when (val item = condition) {
            is TriggerCondition.OnCounterCountReached -> when {
                details == null -> getString(R.string.condition_debug_details_missing)
                details?.actualValue == null -> getString(R.string.condition_debug_counter_missing, item.counterName)
                else -> getString(if (isFulfilled) R.string.condition_debug_counter_pass else R.string.condition_debug_counter_mismatch,
                    item.counterName, details?.actualValue.numberText(this),
                    "${item.comparisonOperation.symbol()} ${details?.expectedValue.numberText(this)}")
            }
            is TriggerCondition.OnTimerReached -> when {
                item.isScheduled && isFulfilled -> getString(R.string.timer_schedule_debug_pass)
                item.isScheduled && details?.nextScheduledTimeMs != null -> getString(R.string.timer_schedule_debug_wait,
                    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", resources.configuration.locales[0])
                        .format(java.util.Date(checkNotNull(details?.nextScheduledTimeMs))))
                isFulfilled -> getString(R.string.condition_debug_timer_pass)
                details == null -> getString(R.string.condition_debug_details_missing)
                details?.remainingMs == null -> getString(R.string.condition_debug_timer_missing)
                else -> getString(R.string.condition_debug_timer_remaining,
                    ceil(checkNotNull(details?.remainingMs) / 1000.0).toLong().coerceAtLeast(1))
            }
            is TriggerCondition.OnBroadcastReceived -> getString(if (isFulfilled)
                R.string.condition_debug_broadcast_pass else R.string.condition_debug_broadcast_missing, item.intentAction)
        }
    }
    explanation + (details?.missingCounterName?.takeIf { details?.actualValue != null }?.let {
        "\n" + getString(R.string.condition_debug_reference_counter_missing, it)
    } ?: "")
}

private fun ComparisonOperation.symbol(): String = when (this) {
    ComparisonOperation.GREATER -> ">"
    ComparisonOperation.GREATER_OR_EQUALS -> "≥"
    ComparisonOperation.EQUALS -> "="
    ComparisonOperation.LOWER_OR_EQUALS -> "≤"
    ComparisonOperation.LOWER -> "<"
}

private fun Double?.numberText(context: Context): String = if (this == null || !isFinite())
    context.getString(R.string.condition_debug_value_unknown)
else BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()

// Do not round 79.99% up to 80.0% while explaining why an 80% requirement failed.
private fun Double.percentText(): String = String.format(Locale.getDefault(), "%.1f", floor(coerceIn(0.0, 100.0) * 10) / 10)
