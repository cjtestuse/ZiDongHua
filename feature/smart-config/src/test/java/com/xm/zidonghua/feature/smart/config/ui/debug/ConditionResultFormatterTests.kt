package com.xm.zidonghua.feature.smart.config.ui.debug

import android.content.Context
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import com.xm.zidonghua.core.processing.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], qualifiers = "zh-rCN")
class ConditionResultFormatterTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val id = Identifier(databaseId = 1)
    private val number = ScreenCondition.Number(id, id, "Number", 80, priority = 0,
        detectionArea = Rect(0, 0, 200, 100), comparisonOperation = ComparisonOperation.EQUALS,
        counterValue = CounterOperationValue.Number(8.0))
    private fun result(value: Double?, confidence: Double, detected: Boolean, fulfilled: Boolean = false) =
        ProcessedConditionResult.Screen(fulfilled, detected, number, confidence, null, null,
            ConditionEvaluationDetails(actualValue = value, expectedValue = 8.0))

    @Test fun `an unreadable time selection explains the number format and expected comparison`() {
        val text = result(null, 0.0, false).debugExplanation(context)
        assertTrue(text.contains("未识别到有效数字")); assertTrue(text.contains("= 8"))
        assertTrue(text.contains("01:08")); assertFalse(text.contains("识别值 0"))
    }

    @Test fun `a wrong number is different from an uncertain candidate`() {
        val wrong = result(18.0, 97.5, true).debugExplanation(context)
        assertTrue(wrong.contains("识别值 18")); assertTrue(wrong.contains("不符合"))
        assertTrue(wrong.contains("= 8")); assertTrue(wrong.contains("97.5%"))
        val uncertain = result(8.0, 72.5, false).debugExplanation(context)
        assertTrue(uncertain.contains("候选数字：8")); assertTrue(uncertain.contains("可信度不足"))
        assertTrue(uncertain.contains("72.5%")); assertTrue(uncertain.contains("80%"))
        assertFalse(uncertain.contains("不符合要求"))
    }

    @Test fun `a passing number reports the compared value without failure advice`() {
        val text = result(8.0, 99.0, true, true).debugExplanation(context)
        assertTrue(text.contains("识别值 8")); assertTrue(text.contains("符合要求"))
        assertFalse(text.contains("不符合")); assertFalse(text.contains("不是其中"))
    }

    @Test fun `unavailable pixels and a missing reference image are not described as OCR failure`() {
        val screen = result(null, 0.0, false)
        for (reason in ConditionEvaluationUnavailable.entries) {
            val text = screen.copy(details = ConditionEvaluationDetails(unavailable = reason)).debugExplanation(context)
            assertFalse(text.contains("未识别到有效数字"))
            assertTrue(text.contains(when (reason) {
                ConditionEvaluationUnavailable.DETECTION_AREA -> "检测区域不可用"
                ConditionEvaluationUnavailable.REFERENCE_IMAGE -> "条件图片无法加载"
                ConditionEvaluationUnavailable.DETECTOR -> "屏幕识别暂不可用"
            }))
        }
    }

    @Test fun `an absent target requirement explains why a detected target fails`() {
        val color = ScreenCondition.Color(id, id, "Color", 5, false, 0, 0, Rect(0, 0, 1, 1))
        val text = ProcessedConditionResult.Screen(false, true, color, .99, null, null).debugExplanation(context)
        assertTrue(text.contains("要求目标消失")); assertTrue(text.contains("99.0%")); assertTrue(text.contains("95%"))
    }

    @Test fun `counter failures distinguish a missing counter from an unexpected value`() {
        val counter = TriggerCondition.OnCounterCountReached(id, id, "Counter", "count",
            ComparisonOperation.EQUALS, CounterOperationValue.Number(8.0))
        val text = ProcessedConditionResult.Trigger(false, counter, ConditionEvaluationDetails(actualValue = 3.0,
            expectedValue = 8.0)).debugExplanation(context)
        assertTrue(text.contains("当前为 3")); assertTrue(text.contains("= 8"))
        val missing = ProcessedConditionResult.Trigger(false, counter,
            ConditionEvaluationDetails(missingCounterName = "count")).debugExplanation(context)
        assertTrue(missing.contains("不存在")); assertFalse(missing.contains("当前为 0"))
    }

    @Test fun `timer feedback distinguishes pending missing and fulfilled states`() {
        val timer = TriggerCondition.OnTimerReached(id, id, "Timer", 8_000, true)
        val pending = ProcessedConditionResult.Trigger(false, timer, ConditionEvaluationDetails(remainingMs = 1_200))
        assertTrue(pending.debugExplanation(context).contains("约剩 2 秒"))
        assertTrue(pending.copy(details = ConditionEvaluationDetails()).debugExplanation(context).contains("尚未运行"))
        assertTrue(pending.copy(isFulfilled = true).debugExplanation(context).contains("已达到"))
    }

    @Test fun `a missing broadcast tells the user what to send and when`() {
        val broadcast = TriggerCondition.OnBroadcastReceived(id, id, "Broadcast", "qa.EVENT")
        val text = ProcessedConditionResult.Trigger(false, broadcast).debugExplanation(context)
        assertTrue(text.contains("qa.EVENT")); assertTrue(text.contains("开始调试后发送"))
    }

    @Test fun `confidence below the boundary is not rounded up to a passing threshold`() {
        val text = result(8.0, 79.99, false).debugExplanation(context)
        assertTrue(text.contains("79.9%")); assertFalse(text.contains("80.0%"))
        assertTrue(text.contains("可信度不足"))
    }

    @Test fun `missing debug facts are not mistaken for an OCR or missing counter failure`() {
        val text = result(null, 0.0, false).copy(details = null).debugExplanation(context)
        assertTrue(text.contains("未提供详细数值")); assertFalse(text.contains("未识别到有效数字"))
        val counter = TriggerCondition.OnCounterCountReached(id, id, "Counter", "count",
            ComparisonOperation.EQUALS, CounterOperationValue.Number(8.0))
        assertFalse(ProcessedConditionResult.Trigger(false, counter).debugExplanation(context).contains("不存在"))
    }
    @Test fun `calendar feedback shows the next date rather than only a countdown`() {
        val timer = TriggerCondition.OnTimerReached(id, id, "Plan", 0, false, "0 8 * * *")
        val waiting = ProcessedConditionResult.Trigger(false, timer, ConditionEvaluationDetails(nextScheduledTimeMs = 1_790_000_000_000L))
        val text = waiting.debugExplanation(context)
        assertTrue(text.contains("下次")); assertTrue(text.contains("不") && text.contains("补跑"))
        assertFalse(text.contains("约剩"))
        val due = waiting.copy(isFulfilled = true).debugExplanation(context)
        assertTrue(due.contains("已到达计划时刻")); assertTrue(due.contains("下一个计划时刻"))
    }
}
