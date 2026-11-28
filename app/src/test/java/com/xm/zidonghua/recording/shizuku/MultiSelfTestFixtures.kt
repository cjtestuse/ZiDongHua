package com.xm.zidonghua.recording.shizuku

import com.xm.zidonghua.core.base.gesture.*

internal fun multiSamples(test: RecordingSelfTest, stage: SelfTestStage, start: Long): List<SelfTestSample> {
    val left = test.swipeStart; val right = test.swipeEnd; val width = right.x - left.x
    fun p(t: Long, x: Float) = TouchPoint(t, x, left.y)
    val gesture = if (stage == SelfTestStage.PINCH) TouchGesture(listOf(
        TouchStroke(0, listOf(p(0, left.x + width * .27f), p(600, left.x))),
        TouchStroke(1, listOf(p(0, left.x + width * .73f), p(600, right.x)))))
    else TouchGesture(listOf(TouchStroke(0, listOf(p(0, left.x), p(900, left.x))),
        TouchStroke(1, listOf(p(200, right.x), p(250, right.x))),
        TouchStroke(2, listOf(p(400, right.x), p(450, right.x)))))
    return gesture.frames(50).map { frame -> SelfTestSample(start + frame.timeMs, frame.action,
        SelfTestPoint(frame.pointers.first().x, frame.pointers.first().y), frame.pointers) }.toList()
}
internal fun finishMultiTest(test: RecordingSelfTest) {
    if (test.stage == SelfTestStage.PINCH) multiSamples(test, SelfTestStage.PINCH, 2000).forEach { test.onLocal(it); test.onRecorded(it) }
    if (test.stage == SelfTestStage.HOLD) multiSamples(test, SelfTestStage.HOLD, 3000).forEach { test.onLocal(it); test.onRecorded(it) }
}
