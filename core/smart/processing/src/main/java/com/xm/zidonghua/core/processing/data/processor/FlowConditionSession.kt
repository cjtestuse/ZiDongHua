package com.xm.zidonghua.core.processing.data.processor

import android.graphics.Bitmap
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.state.*
import com.xm.zidonghua.core.processing.data.scaling.ScalingManager
import kotlinx.coroutines.*

/** Timers start on entering this condition context. Counters/broadcasts share the running scene. */
internal class FlowConditionSession(
    val conditionSet: ConditionSet,
    owner: RuleEvent,
    private val state: ProcessingState,
    private val detector: ImageDetector?,
    private val scaling: ScalingManager,
    bitmapSupplier: suspend (String, Int, Int) -> Bitmap?,
    private val frames: suspend () -> Bitmap?,
    clock: () -> Long,
    private val relativeToEntry: Boolean = true,
) : AutoCloseable {
    private val timers = TimersState(listOf(owner.copy(conditions = conditionSet.conditions, actions = emptyList(), enabledOnStart = true)), clock)
    private val conditionState = object : ConditionState, ICountersState by state,
        IBroadcastsState by state, ITimersState by (if (relativeToEntry) timers else state) {}
    private val verifier = ConditionsVerifier(conditionState, detector, scaling, bitmapSupplier, clock = clock)

    init { require(conditionSet.isComplete()); if (relativeToEntry) timers.onProcessingStarted() }

    suspend fun evaluate(): ConditionsResults {
        currentCoroutineContext().ensureActive()
        state.refreshDebugIteration()
        if (relativeToEntry) timers.beginIteration()
        var frame: Bitmap? = null
        var frameSet = false
        verifier.beginFrame(null)
        try {
            val screen = conditionSet.conditions.filterIsInstance<ScreenCondition>()
            if (screen.isNotEmpty()) {
                val available = detector ?: throw AutomationExecutionException(DiagnosticReason.DETECTOR_UNAVAILABLE, "图像检测组件不可用")
                frame = withTimeoutOrNull(2000) {
                    var image = frames()
                    while (image == null) { delay(20); image = frames() }
                    image
                } ?: throw AutomationExecutionException(DiagnosticReason.FRAME_UNAVAILABLE, "未取得屏幕画面，请重试")
                scaling.prepareConditions(screen)
                available.setScreenBitmap(frame)
                frameSet = true
            }
            return verifier.verifyConditions(conditionSet.operator, conditionSet.conditions, checkAll = true).also { results ->
                if (results.getAllConditionsResults().any { it.details?.unavailable != null })
                    throw AutomationExecutionException(DiagnosticReason.MISSING_RESOURCE, "条件识别资源不可用，请检查图片、区域和识别模型")
            }
        } finally {
            if (frameSet) detector?.releaseScreenBitmap(checkNotNull(frame))
            verifier.endFrame()
        }
    }

    override fun close() { timers.onProcessingStopped(); verifier.endFrame() }
}
