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
package com.xm.zidonghua.core.processing.data.processor

import com.xm.zidonghua.core.base.diagnostics.*
import android.graphics.Bitmap

import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.detection.DetectionResult
import com.xm.zidonghua.core.detection.NumberFormatType as DetectionNumberFormatType
import com.xm.zidonghua.core.domain.model.condition.NumberFormatType as DomainNumberFormatType
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.ConditionOperator
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.ComparisonOperation
import com.xm.zidonghua.core.processing.data.processor.state.ConditionState
import com.xm.zidonghua.core.processing.data.scaling.ScalingManager
import com.xm.zidonghua.core.processing.data.scaling.ScreenConditionScalingInfo
import com.xm.zidonghua.core.processing.domain.SmartProcessingListener
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import com.xm.zidonghua.core.processing.domain.model.ConditionEvaluationDetails
import com.xm.zidonghua.core.processing.domain.model.ConditionEvaluationUnavailable

import kotlinx.coroutines.yield

import kotlin.math.abs

private const val DOUBLE_EQUALS_EPSILON = 1e-9

internal class ConditionsVerifier(
    private val state: ConditionState,
    private val imageDetector: ImageDetector?,
    private val scalingManager: ScalingManager,
    private val bitmapSupplier: suspend (String, Int, Int) -> Bitmap?,
    private val progressListener: SmartProcessingListener? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private var frameSequence: Long? = null
    private val frameResults = mutableMapOf<ScreenCondition, DetectionResult>()
    private var beforeDetection: () -> Unit = {}

    /** Cache pixels-only recognition; counters, timers and comparisons are always evaluated afresh. */
    fun beginFrame(sequence: Long?, bindFrame: () -> Unit = {}) {
        if (sequence == null || sequence != frameSequence) frameResults.clear()
        frameSequence = sequence
        beforeDetection = bindFrame
    }

    fun endFrame() { beforeDetection = {} }

    private suspend fun detect(condition: ScreenCondition, recognition: suspend () -> DetectionResult): DetectionResult {
        if (frameSequence != null) frameResults[condition]?.let { return it }
        beforeDetection()
        return recognition().also { if (frameSequence != null) frameResults[condition] = it }
    }

    /** List of results for the last call to verifyConditions. */
    private val verificationResults: ConditionsResults = ConditionsResults()

    /**
     * Set only during a [verifyConditions], it contains the system time at verification start.
     * This allows to use the same reference time for all conditions during the same verification loop.
     */
    private var currentVerificationTsMs: Long? = null
    private var collectDetails: Boolean = false

    suspend fun verifyConditions(@ConditionOperator operator: Int, conditions: List<Condition>, checkAll: Boolean = false): ConditionsResults {
        verificationResults.reset()
        collectDetails = checkAll
        currentVerificationTsMs = clock()

        var verificationResult: ProcessedConditionResult
        for ((index, condition) in conditions.withIndex()) {
            verificationResult = verifyCondition(condition, index)
            verificationResults.addResult(condition.getValidId(), verificationResult)

            if (!checkAll && operator == OR && verificationResult.isFulfilled) {
                verificationResults.setFulfilledState(true)
                return verificationResults
            }
            if (!checkAll && operator == AND && !verificationResult.isFulfilled) {
                verificationResults.setFulfilledState(false)
                return verificationResults
            }

            yield()
        }

        verificationResults.setFulfilledState(if (operator == AND)
            verificationResults.getAllConditionsResults().all { it.isFulfilled }
        else verificationResults.getAllConditionsResults().any { it.isFulfilled })
        return verificationResults
    }

    private suspend fun verifyCondition(condition: Condition, index: Int): ProcessedConditionResult =
        DiagnosticLog.trace(DiagnosticOperation.CONDITION, mapOf(DiagnosticMetric.KIND to condition.diagnosticKind().code),
            sampled = !collectDetails, parent = DiagnosticLog.context.copy(condition = index)) { diagnostic ->
        val result = when (condition) {
            is ScreenCondition.Color -> verifyColorCondition(condition)
            is ScreenCondition.Image -> verifyImageCondition(condition)
            is ScreenCondition.Text -> verifyTextCondition(condition)
            is ScreenCondition.Number -> verifyNumberCondition(condition)
            is TriggerCondition -> condition.toConditionResult(verifyTriggerCondition(condition))
        }
        val reason = when (result.details?.unavailable) {
            ConditionEvaluationUnavailable.DETECTOR -> DiagnosticReason.DETECTOR_UNAVAILABLE
            ConditionEvaluationUnavailable.REFERENCE_IMAGE -> DiagnosticReason.REFERENCE_IMAGE_MISSING
            ConditionEvaluationUnavailable.DETECTION_AREA -> DiagnosticReason.SCALING_UNAVAILABLE
            null -> when {
                result.isFulfilled -> DiagnosticReason.NONE
                condition is TriggerCondition.OnBroadcastReceived -> DiagnosticReason.BROADCAST_NOT_RECEIVED
                condition is TriggerCondition.OnTimerReached -> if (state.getTimerEndMs(condition.getValidId()) == null)
                    DiagnosticReason.TIMER_NOT_ARMED else DiagnosticReason.TIMER_NOT_DUE
                condition is TriggerCondition.OnCounterCountReached && state.getCounterValue(condition.counterName) == null -> DiagnosticReason.COUNTER_MISSING
                else -> DiagnosticReason.CONDITIONS_UNMET
            }
        }
        diagnostic.finish(if (result.details?.unavailable != null) DiagnosticOutcome.REJECTED else if (result.isFulfilled)
            DiagnosticOutcome.FULFILLED else DiagnosticOutcome.UNMET, reason,
            metrics = buildMap {
                val screen = result as? ProcessedConditionResult.Screen
                put(DiagnosticMetric.OBSERVATION, if (screen?.haveBeenDetected == true) 1L else 0L)
                if (condition is ScreenCondition && screen != null) {
                    val multiplier = if (condition is ScreenCondition.Image || condition is ScreenCondition.Color) 10000 else 100
                    put(DiagnosticMetric.MATCH_SCORE_BP, (screen.confidenceRate.takeIf { it.isFinite() } ?: 0.0)
                        .times(multiplier).toLong().coerceIn(0, 10000))
                    put(DiagnosticMetric.THRESHOLD_PERCENT, condition.threshold.toLong())
                }
            })
        result
    }

    private fun verifyTriggerCondition(condition: TriggerCondition): Boolean =
        when (condition) {
            is TriggerCondition.OnBroadcastReceived -> verifyOnBroadcastReceived(condition)
            is TriggerCondition.OnCounterCountReached -> verifyOnCounterReached(condition)
            is TriggerCondition.OnTimerReached -> verifyOnTimerReached(condition)
        }

    private fun verifyOnBroadcastReceived(condition: TriggerCondition.OnBroadcastReceived): Boolean =
        state.isBroadcastReceived(condition)

    private fun verifyOnCounterReached(condition: TriggerCondition.OnCounterCountReached): Boolean =
        state.getCounterValue(condition.counterName)?.let { counterValue ->

            val operandValue = when (val operationValue = condition.counterValue) {
                is CounterOperationValue.Counter -> state.getCounterValue(operationValue.value) ?: 0.0
                is CounterOperationValue.Number -> operationValue.value
            }

            when (condition.comparisonOperation) {
                ComparisonOperation.GREATER -> counterValue > operandValue
                ComparisonOperation.GREATER_OR_EQUALS -> counterValue >= operandValue
                ComparisonOperation.EQUALS -> abs(counterValue - operandValue) < DOUBLE_EQUALS_EPSILON
                ComparisonOperation.LOWER_OR_EQUALS -> counterValue <= operandValue
                ComparisonOperation.LOWER -> counterValue < operandValue
            }
        } ?: false

    private fun verifyOnTimerReached(condition: TriggerCondition.OnTimerReached): Boolean {
        if (condition.isScheduled) {
            val now = currentVerificationTsMs ?: return false
            val scheduled = state.getTimerEndMs(condition.getValidId()) ?: return false
            return state.getTimerDue(condition.getValidId()) != false && now >= scheduled &&
                now - scheduled < com.xm.zidonghua.core.domain.model.schedule.CronSchedule.MINUTE_MS
        }
        state.getTimerDue(condition.getValidId())?.let { return it }
        val currentTsMs = currentVerificationTsMs ?: return false
        val timerEndMs = state.getTimerEndMs(condition.getValidId()) ?: return false

        return if (currentTsMs > timerEndMs) {
            if (condition.restartWhenReached) state.setTimerStartToNow(condition)

            true
        } else false
    }

    private suspend fun verifyColorCondition(condition: ScreenCondition.Color): ProcessedConditionResult.Screen {

        if (imageDetector == null) return condition.toInvalidConditionResult(ConditionEvaluationUnavailable.DETECTOR)

        val conditionScalingInfo = scalingManager
            .getScreenConditionScalingInfo(condition) as? ScreenConditionScalingInfo.Color
            ?: return condition.toInvalidConditionResult()

        val detectionResult = detect(condition) { checkNotNull(imageDetector).detectColor(
            conditionColor = condition.color,
            detectionArea = conditionScalingInfo.detectionArea,
            threshold = condition.threshold,
        ) }

        val result = ProcessedConditionResult.Screen(
            isFulfilled = detectionResult.isDetected == condition.shouldBeDetected,
            haveBeenDetected = detectionResult.isDetected,
            condition = condition,
            confidenceRate = detectionResult.confidenceRate,
            position = scalingManager.scaleUpDetectionResult(detectionResult.position),
            size = scalingManager.scaleUpDetectionResult(detectionResult.size),
        )

        progressListener?.onScreenConditionProcessingCompleted(result)
        return result
    }

    private suspend fun verifyImageCondition(condition: ScreenCondition.Image): ProcessedConditionResult.Screen {

        if (imageDetector == null) return condition.toInvalidConditionResult(ConditionEvaluationUnavailable.DETECTOR)

        val conditionScalingInfo = scalingManager
            .getScreenConditionScalingInfo(condition) as? ScreenConditionScalingInfo.Image
            ?: return condition.toInvalidConditionResult()

        val detectionResult = frameResults[condition].takeIf { frameSequence != null } ?: run {
            val bitmap = bitmapSupplier(condition.path, conditionScalingInfo.imageArea.width(), conditionScalingInfo.imageArea.height())
                ?: return condition.toInvalidConditionResult(ConditionEvaluationUnavailable.REFERENCE_IMAGE)
                    .also { progressListener?.onScreenConditionProcessingCompleted(it) }
            detect(condition) {
                val engine = checkNotNull(imageDetector)
                val area = conditionScalingInfo.imageArea
                val allowed = conditionScalingInfo.detectionArea
                fun match(region: android.graphics.Rect) = engine.detectImage(bitmap, area.width(), area.height(), region, condition.threshold)
                engine.setImageSearchResolution(0)
                if (condition.detectionType != com.xm.zidonghua.core.domain.model.EXACT && allowed.contains(area)) {
                    val hint = android.graphics.Rect(area).apply { inset(-1, -1); intersect(allowed) }
                    val anchored = match(hint)
                    if (anchored.isDetected) return@detect anchored
                }
                if (condition.detectionType != com.xm.zidonghua.core.domain.model.EXACT)
                    engine.setImageSearchResolution(scalingManager.imageSearchResolution)
                match(allowed)
            }
        }
        val result = ProcessedConditionResult.Screen(
            isFulfilled = detectionResult.isDetected == condition.shouldBeDetected,
            haveBeenDetected = detectionResult.isDetected,
            condition = condition,
            position = scalingManager.scaleUpDetectionResult(detectionResult.position),
            confidenceRate = detectionResult.confidenceRate,
            size = scalingManager.scaleUpDetectionResult(detectionResult.size),
        )

        progressListener?.onScreenConditionProcessingCompleted(result)
        return result
    }

    private suspend fun verifyNumberCondition(condition: ScreenCondition.Number): ProcessedConditionResult.Screen {

        if (imageDetector == null) return condition.toInvalidConditionResult(ConditionEvaluationUnavailable.DETECTOR)

        val conditionScalingInfo = scalingManager
            .getScreenConditionScalingInfo(condition) as? ScreenConditionScalingInfo.Number
            ?: return condition.toInvalidConditionResult()

        val detectionResult = detect(condition) { checkNotNull(imageDetector).detectNumber(
            detectionArea = conditionScalingInfo.detectionArea,
            threshold = condition.threshold,
            numberFormatType = condition.numberFormatType.toDetectionNumberFormatType(),
        ) }

        // Live screen preview needs numeric comparison facts as well as confidence.
        // Trigger listeners and ordinary execution retain their existing allocation behavior.
        val retainDetails = collectDetails || progressListener != null
        val numberDetected: Double? = detectionResult.numberDetected
        val operandValue = if (retainDetails || (detectionResult.isDetected && numberDetected != null))
            condition.counterValue.resolveOperandValue() else 0.0
        val missingCounter = if (retainDetails) condition.counterValue.missingCounterName() else null
        val result =
            if (!detectionResult.isDetected || numberDetected == null) ProcessedConditionResult.Screen(
                isFulfilled = false,
                haveBeenDetected = detectionResult.isDetected,
                condition = condition,
                confidenceRate = detectionResult.confidenceRate,
                position = scalingManager.scaleUpDetectionResult(detectionResult.position),
                size = scalingManager.scaleUpDetectionResult(detectionResult.size),
                details = if (retainDetails) ConditionEvaluationDetails(actualValue = numberDetected,
                    expectedValue = operandValue, missingCounterName = missingCounter) else null,
            )
            else {
                val comparisonResult = when (condition.comparisonOperation) {
                    ComparisonOperation.GREATER -> numberDetected > operandValue
                    ComparisonOperation.GREATER_OR_EQUALS -> numberDetected >= operandValue
                    ComparisonOperation.EQUALS -> abs(numberDetected - operandValue) < DOUBLE_EQUALS_EPSILON
                    ComparisonOperation.LOWER_OR_EQUALS -> numberDetected <= operandValue
                    ComparisonOperation.LOWER -> numberDetected < operandValue
                }

                ProcessedConditionResult.Screen(
                    isFulfilled = comparisonResult,
                    haveBeenDetected = true,
                    condition = condition,
                    position = scalingManager.scaleUpDetectionResult(detectionResult.position),
                    confidenceRate = detectionResult.confidenceRate,
                    size = scalingManager.scaleUpDetectionResult(detectionResult.size),
                    details = if (retainDetails) ConditionEvaluationDetails(actualValue = numberDetected,
                        expectedValue = operandValue, missingCounterName = missingCounter) else null,
                )
            }

        progressListener?.onScreenConditionProcessingCompleted(result)
        return result
    }

    private suspend fun verifyTextCondition(condition: ScreenCondition.Text): ProcessedConditionResult.Screen {

        if (imageDetector == null) return condition.toInvalidConditionResult(ConditionEvaluationUnavailable.DETECTOR)

        val conditionScalingInfo = scalingManager
            .getScreenConditionScalingInfo(condition) as? ScreenConditionScalingInfo.Text
            ?: return condition.toInvalidConditionResult()

        val detectionResult = detect(condition) { checkNotNull(imageDetector).detectText(
            conditionText = condition.text,
            recognitionModelId = condition.alphabet.name,
            detectionArea = conditionScalingInfo.detectionArea,
            threshold = condition.threshold,
        ) }

        val result = ProcessedConditionResult.Screen(
            isFulfilled = detectionResult.isDetected == condition.shouldBeDetected,
            haveBeenDetected = detectionResult.isDetected,
            condition = condition,
            position = scalingManager.scaleUpDetectionResult(detectionResult.position),
            confidenceRate = detectionResult.confidenceRate,
            size = scalingManager.scaleUpDetectionResult(detectionResult.size),
        )

        progressListener?.onScreenConditionProcessingCompleted(result)
        return result
    }

    private fun ScreenCondition.toInvalidConditionResult(
        unavailable: ConditionEvaluationUnavailable = ConditionEvaluationUnavailable.DETECTION_AREA,
    ): ProcessedConditionResult.Screen =
        ProcessedConditionResult.Screen(
            isFulfilled = false,
            haveBeenDetected = false,
            condition = this,
            confidenceRate = 0.0,
            position = null,
            size = null,
            details = if (collectDetails || progressListener != null) ConditionEvaluationDetails(unavailable = unavailable) else null,
        )

    private fun TriggerCondition.toConditionResult(positive: Boolean): ProcessedConditionResult.Trigger =
        ProcessedConditionResult.Trigger(
            isFulfilled = positive,
            condition = this,
            scheduledOccurrenceMs = if (positive && this is TriggerCondition.OnTimerReached && isScheduled)
                state.getTimerEndMs(getValidId()) else null,
            details = if (!collectDetails) null else when (this) {
                is TriggerCondition.OnCounterCountReached -> {
                    val actual = state.getCounterValue(counterName)
                    ConditionEvaluationDetails(actualValue = actual, expectedValue = counterValue.resolveOperandValue(),
                        missingCounterName = if (actual == null) counterName else counterValue.missingCounterName())
                }
                is TriggerCondition.OnTimerReached -> ConditionEvaluationDetails(nextScheduledTimeMs =
                    if (isScheduled) state.getTimerEndMs(getValidId()) else null, remainingMs =
                    if (positive) 0L else state.getTimerEndMs(getValidId())?.let {
                        (it - checkNotNull(currentVerificationTsMs)).coerceAtLeast(0L)
                    })
                is TriggerCondition.OnBroadcastReceived -> null
            },
        )

    private fun CounterOperationValue.resolveOperandValue(): Double = when (this) {
        is CounterOperationValue.Number -> value
        is CounterOperationValue.Counter -> state.getCounterValue(value) ?: 0.0
    }

    private fun CounterOperationValue.missingCounterName(): String? =
        (this as? CounterOperationValue.Counter)?.value?.takeIf { state.getCounterValue(it) == null }
}

private fun DomainNumberFormatType.toDetectionNumberFormatType(): DetectionNumberFormatType =
    when (this) {
        DomainNumberFormatType.AUTO -> DetectionNumberFormatType.AUTO
        DomainNumberFormatType.DOT_DECIMAL -> DetectionNumberFormatType.DOT_DECIMAL
        DomainNumberFormatType.COMMA_DECIMAL -> DetectionNumberFormatType.COMMA_DECIMAL
    }
