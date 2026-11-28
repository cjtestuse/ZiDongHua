package com.xm.zidonghua.feature.smart.debugging

import android.graphics.Point
import android.graphics.Rect
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.core.processing.domain.model.DetectionState
import com.xm.zidonghua.core.processing.domain.model.ConditionTestResult
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.conditiontry.TryImageConditionViewModel
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.uistate.ScreenConditionResultUiState
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.uistate.mapping.toConditionUiState
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.conditiontry.configureThreshold
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ConditionPreviewTests {
    private val color = ScreenCondition.Color(Identifier(databaseId = 1), Identifier(databaseId = 2),
        "Color", 10, true, 0, 0, Rect(0, 0, 40, 20))
    private fun result(condition: ScreenCondition = color) = ProcessedConditionResult.Screen(
        true, true, condition, .98, Point(100, 60), Point(20, 10))

    @Test fun `color preview uses configured region around detected center`() {
        val shown = result().toConditionUiState()
        assertEquals(Rect(80, 50, 120, 70), shown.coordinates)
        assertEquals(.98, shown.confidenceRate, 0.0)
    }

    @Test fun `image preview uses detected dimensions and absent position has no box`() {
        val image = ScreenCondition.Image(Identifier(databaseId = 3), Identifier(databaseId = 2),
            "Image", 10, true, 0, "test.png", Rect(0, 0, 50, 50), 0)
        assertEquals(Rect(90, 55, 110, 65), result(image).toConditionUiState().coordinates)
        assertEquals(Rect(), result(image).copy(position = null).toConditionUiState().coordinates)
        assertEquals(Rect(), result(image).copy(position = Point()).toConditionUiState().coordinates)
    }

    @Test fun `preview carries the exact comparison snapshot even with perfect recognition`() {
        val original = result(number).copy(isFulfilled = false, confidenceRate = 100.0,
            details = com.xm.zidonghua.core.processing.domain.model.ConditionEvaluationDetails(
                actualValue = 7.0, expectedValue = 8.0))
        val shown = original.toConditionUiState()
        assertFalse(shown.positive)
        assertSame(original, shown.sourceResult)
        assertEquals(7.0, shown.sourceResult!!.details!!.actualValue!!, 0.0)
    }

    @Test fun `OCR confidence percentages are normalized once for preview`() {
        val shown = result(number).copy(confidenceRate = 72.5).toConditionUiState()
        assertEquals(.725, shown.confidenceRate, 0.0)
        assertTrue(shown.resultText!!.contains("72"))
        assertFalse(shown.resultText!!.contains("100"))
        assertEquals(.98, result().toConditionUiState().confidenceRate, 0.0)
    }

    @Test fun `repeated equal detections refresh preview expiry and stopping clears it`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val input = MutableSharedFlow<ConditionTestResult?>(replay = 1)
            val running = MutableStateFlow(DetectionState.DETECTING)
            val repository = mockk<SmartProcessingRepository> {
                every { conditionTestResults } returns input
                every { detectionState } returns running
            }
            val model = TryImageConditionViewModel(repository)
            model.setThreshold(10)
            var shown: ScreenConditionResultUiState? = null
            backgroundScope.launch(dispatcher) { model.displayResults.collect { shown = it } }
            input.emit(ConditionTestResult(result())); runCurrent(); assertNotNull(shown)
            advanceTimeBy(2500); input.emit(ConditionTestResult(result())); runCurrent()
            advanceTimeBy(2500); runCurrent(); assertNotNull(shown)
            advanceTimeBy(501); runCurrent(); assertNull(shown)
            input.emit(ConditionTestResult(result(), processingDurationMs = 5000)); runCurrent()
            advanceTimeBy(4000); runCurrent(); assertNotNull(shown)
            advanceTimeBy(1501); runCurrent(); assertNull(shown)
            input.emit(ConditionTestResult(result())); runCurrent(); assertNotNull(shown)
            running.value = DetectionState.READY; runCurrent(); assertNull(shown)
        } finally { Dispatchers.resetMain() }
    }
    private val number get() = ScreenCondition.Number(Identifier(databaseId=3), color.eventId, "Number",80,
        priority=0,detectionArea=Rect(0,0,40,20),comparisonOperation=com.xm.zidonghua.core.domain.model.counter.ComparisonOperation.EQUALS,
        counterValue=com.xm.zidonghua.core.domain.model.counter.CounterOperationValue.Number(8.0))

    @Test fun `all four condition types lay out their actual threshold without slider overflow`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val context = androidx.appcompat.view.ContextThemeWrapper(app, com.xm.zidonghua.core.ui.R.style.AppTheme)
        val text = ScreenCondition.Text(Identifier(databaseId=4), color.eventId, "Text",90,true,0,"Gmail",Rect(0,0,40,20),
            com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet.LATIN)
        val image = ScreenCondition.Image(Identifier(databaseId=5), color.eventId,"Image",20,true,0,"test.png",Rect(0,0,40,20),0)
        for (condition in listOf(color, image, number, text)) {
            val slider = com.google.android.material.slider.Slider(context)
            slider.configureThreshold(condition)
            slider.measure(android.view.View.MeasureSpec.makeMeasureSpec(800,android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(200,android.view.View.MeasureSpec.AT_MOST))
            slider.layout(0,0,800,slider.measuredHeight)
            assertEquals(condition.threshold.toFloat(),slider.value)
            assertEquals(if (condition is ScreenCondition.Number || condition is ScreenCondition.Text) 100f else 20f,slider.valueTo)
        }
    }
    @Test fun `closing preview before capture starts cancels the delayed run`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository=mockk<SmartProcessingRepository>(relaxed=true) {
                every { conditionTestResults } returns MutableStateFlow(null)
                every { detectionState } returns MutableStateFlow(DetectionState.RECORDING)
            }
            val model=TryImageConditionViewModel(repository)
            val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            model.startTry(app,com.xm.zidonghua.core.domain.model.scenario.Scenario(color.eventId,"Scene",720),number)
            model.stopTry();advanceUntilIdle()
            coVerify(exactly=0) { repository.tryScreenCondition(any(),any(),any()) }
            assertEquals(80,model.getSelectedThreshold())
        } finally { Dispatchers.resetMain() }
    }
    @Test fun `rapid slider changes retest only the latest draft and numeric failures remain failures`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val input=MutableSharedFlow<ConditionTestResult?>(replay=1)
            val state=MutableStateFlow(DetectionState.RECORDING)
            val repository=mockk<SmartProcessingRepository>(relaxed=true) {
                every { conditionTestResults } returns input
                every { detectionState } returns state
                every { stopDetection() } answers { state.value=DetectionState.RECORDING }
                coEvery { tryScreenCondition(any(),any(),any()) } coAnswers { state.value=DetectionState.DETECTING }
            }
            val model=TryImageConditionViewModel(repository)
            val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            model.startTry(app,com.xm.zidonghua.core.domain.model.scenario.Scenario(color.eventId,"Scene",720),number)
            advanceTimeBy(501);runCurrent()
            model.setThreshold(90);model.setThreshold(95)
            advanceTimeBy(201);runCurrent()
            coVerify(exactly=1) { repository.tryScreenCondition(any(),any(),match { it.threshold==95 }) }
            assertEquals(95,model.getSelectedThreshold())
            var displayed: ScreenConditionResultUiState?=null
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.displayResults.collect { displayed=it } }
            input.emit(ConditionTestResult(result(number).copy(isFulfilled=false)));runCurrent()
            assertEquals(false,displayed?.positive)
            model.stopTry()
        } finally { Dispatchers.resetMain() }
    }

}
