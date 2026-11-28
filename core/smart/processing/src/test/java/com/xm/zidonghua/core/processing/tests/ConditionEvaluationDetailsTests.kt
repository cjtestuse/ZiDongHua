package com.xm.zidonghua.core.processing.tests

import android.graphics.Point
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.detection.DetectionResult
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.WHOLE_SCREEN
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.processing.data.processor.ConditionsVerifier
import com.xm.zidonghua.core.processing.data.processor.state.ProcessingState
import com.xm.zidonghua.core.processing.data.scaling.*
import com.xm.zidonghua.core.processing.domain.model.*
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class ConditionEvaluationDetailsTests {
    private val id = Identifier(databaseId = 1)
    private val area = Rect(10, 20, 100, 150)
    private val number = ScreenCondition.Number(id, id, "Number", 80, priority = 0,
        detectionArea = area, comparisonOperation = ComparisonOperation.EQUALS,
        counterValue = CounterOperationValue.Number(8.0))
    private val state = mockk<ProcessingState>(relaxed = true)
    private val detector = mockk<ImageDetector>()
    private val scaling = mockk<ScalingManager> {
        every { getScreenConditionScalingInfo(any()) } answers {
            when (val item = firstArg<ScreenCondition>()) {
                is ScreenCondition.Number -> ScreenConditionScalingInfo.Number(item, item.detectionArea)
                is ScreenCondition.Image -> ScreenConditionScalingInfo.Image(item, area, area)
                else -> error("Unexpected condition")
            }
        }
        every { scaleUpDetectionResult(any()) } answers { firstArg<Point>() }
    }
    private fun verifier(imageDetector: ImageDetector? = detector) =
        ConditionsVerifier(state, imageDetector, scaling, { _, _, _ -> null })

    @Test fun `a numeric mismatch retains the actual and required values`() = runTest {
        every { detector.detectNumber(any(), any(), any()) } returns DetectionResult(true, 97.5, numberDetected = 18.0)
        val result = verifier().verifyConditions(AND, listOf(number), checkAll = true).getAllConditionsResults().single()
            as ProcessedConditionResult.Screen
        assertFalse(result.isFulfilled)
        assertEquals(18.0, result.details!!.actualValue!!, 0.0)
        assertEquals(8.0, result.details!!.expectedValue!!, 0.0)
        assertEquals(97.5, result.confidenceRate, 0.0)
    }

    @Test fun `a low confidence candidate is retained without passing the condition`() = runTest {
        every { detector.detectNumber(any(), any(), any()) } returns DetectionResult(false, 72.5, numberDetected = 8.0)
        val result = verifier().verifyConditions(AND, listOf(number), true).getAllConditionsResults().single()
            as ProcessedConditionResult.Screen
        assertFalse(result.isFulfilled); assertFalse(result.haveBeenDetected)
        assertEquals(8.0, result.details!!.actualValue!!, 0.0)
        assertEquals(72.5, result.confidenceRate, 0.0)
    }

    @Test fun `no numeric recognition is distinguishable from a wrong number`() = runTest {
        every { detector.detectNumber(any(), any(), any()) } returns DetectionResult()
        val result = verifier().verifyConditions(AND, listOf(number), true).getAllConditionsResults().single()
        assertFalse(result.isFulfilled); assertNull(result.details!!.actualValue)
        assertEquals(8.0, result.details!!.expectedValue!!, 0.0)
        assertNull(result.details!!.unavailable)
    }

    @Test fun `regular execution retains its decision without debug detail allocations`() = runTest {
        every { detector.detectNumber(any(), any(), any()) } returns DetectionResult(true, 95.0, numberDetected = 8.0)
        val verifier = verifier()
        assertNotNull(verifier.verifyConditions(AND, listOf(number), true).getAllConditionsResults().single().details)
        val regular = verifier.verifyConditions(AND, listOf(number)).getAllConditionsResults().single()
        assertTrue(regular.isFulfilled); assertNull(regular.details)
    }

    @Test fun `live preview listener receives numeric mismatch facts without changing the verdict`() = runTest {
        every { detector.detectNumber(any(), any(), any()) } returns DetectionResult(true, 100.0, numberDetected = 7.0)
        val listener = mockk<com.xm.zidonghua.core.processing.domain.SmartProcessingListener>(relaxed = true)
        val preview = ConditionsVerifier(state, detector, scaling, { _, _, _ -> null }, listener)
        val result = preview.verifyConditions(AND, listOf(number)).getAllConditionsResults().single()
            as ProcessedConditionResult.Screen
        assertFalse(result.isFulfilled)
        assertEquals(7.0, result.details!!.actualValue!!, 0.0)
        assertEquals(8.0, result.details!!.expectedValue!!, 0.0)
        verify { listener.onScreenConditionProcessingCompleted(result) }
    }

    @Test fun `a missing numeric reference retains the existing zero fallback and reports it`() = runTest {
        every { detector.detectNumber(any(), any(), any()) } returns DetectionResult(true, 95.0, numberDetected = 0.0)
        every { state.getCounterValue("missing") } returns null
        val item = number.copy(counterValue = CounterOperationValue.Counter("missing"))
        val result = verifier().verifyConditions(AND, listOf(item), true).getAllConditionsResults().single()
        assertTrue(result.isFulfilled)
        assertEquals("missing", result.details!!.missingCounterName)
        assertEquals(0.0, result.details!!.expectedValue!!, 0.0)
    }

    @Test fun `invalid area and unavailable detector have distinct explanations`() = runTest {
        every { scaling.getScreenConditionScalingInfo(any()) } returns null
        val invalid = verifier().verifyConditions(AND, listOf(number), true).getAllConditionsResults().single()
        assertEquals(ConditionEvaluationUnavailable.DETECTION_AREA, invalid.details!!.unavailable)
        val unavailable = verifier(null).verifyConditions(AND, listOf(number), true).getAllConditionsResults().single()
        assertEquals(ConditionEvaluationUnavailable.DETECTOR, unavailable.details!!.unavailable)
        verify(exactly = 0) { detector.detectNumber(any(), any(), any()) }
    }

    @Test fun `a missing condition image is reported separately from a non match`() = runTest {
        val image = ScreenCondition.Image(id, id, "Image", 5, true, 0, "missing.png", area, WHOLE_SCREEN)
        val result = verifier().verifyConditions(AND, listOf(image), true).getAllConditionsResults().single()
        assertEquals(ConditionEvaluationUnavailable.REFERENCE_IMAGE, result.details!!.unavailable)
    }

    @Test fun `invalid screen regions cannot fulfill an absent target condition`() = runTest {
        val display = mockk<com.xm.zidonghua.core.display.config.DisplayConfigManager>(relaxed = true) {
            every { displayConfig.sizePx } returns Point(100, 100)
        }
        val outside = Rect(90, 90, 120, 130)
        val conditions = listOf(
            ScreenCondition.Color(Identifier(databaseId = 11), id, "Color", 0, false, 0, 0, outside),
            ScreenCondition.Text(Identifier(databaseId = 12), id, "Text", 90, false, 1, "Test", outside,
                com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet.LATIN),
            ScreenCondition.Image(Identifier(databaseId = 13), id, "Image", 0, false, 2, "image.png", outside,
                com.xm.zidonghua.core.domain.model.EXACT),
            number.copy(id = Identifier(databaseId = 14), detectionArea = outside),
        )
        val nativeScaling = ScalingManager(display)
        nativeScaling.startScaling(400.0, listOf(com.xm.zidonghua.core.domain.model.event.RuleEvent(
            id, id, "Regions", AND, conditions = conditions)))
        val verifier = ConditionsVerifier(state, detector, nativeScaling, { _, _, _ -> error("Invalid image must not load") })
        val results = verifier.verifyConditions(AND, conditions, true).getAllConditionsResults()
        assertEquals(4, results.size)
        results.forEach {
            assertFalse(it.isFulfilled)
            assertEquals(ConditionEvaluationUnavailable.DETECTION_AREA, it.details!!.unavailable)
        }
        verify { detector wasNot Called }
    }

    @Test fun `counter debug results snapshot the values used by the check`() = runTest {
        every { state.getCounterValue("count") } returns 3.0
        val item = TriggerCondition.OnCounterCountReached(id, id, "Counter", "count",
            ComparisonOperation.EQUALS, CounterOperationValue.Number(8.0))
        val result = verifier().verifyConditions(AND, listOf(item), true).getAllConditionsResults().single()
        assertFalse(result.isFulfilled)
        assertEquals(3.0, result.details!!.actualValue!!, 0.0)
        assertEquals(8.0, result.details!!.expectedValue!!, 0.0)
    }

    @Test fun `a missing counter is distinguishable from its zero value`() = runTest {
        every { state.getCounterValue("missing") } returns null
        val item = TriggerCondition.OnCounterCountReached(id, id, "Counter", "missing",
            ComparisonOperation.EQUALS, CounterOperationValue.Number(0.0))
        val result = verifier().verifyConditions(AND, listOf(item), true).getAllConditionsResults().single()
        assertFalse(result.isFulfilled); assertNull(result.details!!.actualValue)
        assertEquals("missing", result.details!!.missingCounterName)
    }

    @Test fun `timer checks expose remaining time without restarting a pending timer`() = runTest {
        val item = TriggerCondition.OnTimerReached(id, id, "Timer", 10_000, true)
        every { state.getTimerDue(1) } returns false
        every { state.getTimerEndMs(1) } returns System.currentTimeMillis() + 10_000
        val result = verifier().verifyConditions(AND, listOf(item), true).getAllConditionsResults().single()
        assertFalse(result.isFulfilled); assertTrue(result.details!!.remainingMs!! in 1..10_000)
        verify(exactly = 0) { state.setTimerStartToNow(any()) }
    }

    @Test fun `a latched due timer is not reported as waiting after its automatic restart`() = runTest {
        val item = TriggerCondition.OnTimerReached(id, id, "Timer", 10_000, true)
        every { state.getTimerDue(1) } returns true
        every { state.getTimerEndMs(1) } returns System.currentTimeMillis() + 10_000
        val result = verifier().verifyConditions(AND, listOf(item), true).getAllConditionsResults().single()
        assertTrue(result.isFulfilled); assertEquals(0L, result.details!!.remainingMs)
    }
}
