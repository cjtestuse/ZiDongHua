package com.xm.zidonghua.core.domain.model.action

/** Repetition applies to one click, swipe or touch operation; delay includes the last repetition. */
interface RepeatableGesture {
    val repeatCount: Int
    val isRepeatInfinite: Boolean
    val repeatDelayMs: Long
    fun isRepeatConfigurationValid(): Boolean =
        (isRepeatInfinite || repeatCount in 1..MAX_REPEAT_COUNT) && repeatDelayMs in 0..MAX_REPEAT_DELAY_MS
}
const val MAX_REPEAT_COUNT = 99999
const val MAX_REPEAT_DELAY_MS = 3_600_000L
