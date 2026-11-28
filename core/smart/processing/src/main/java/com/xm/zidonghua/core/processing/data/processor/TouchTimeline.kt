package com.xm.zidonghua.core.processing.data.processor

import android.os.Build
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.domain.model.action.*

/** Execution-only optimization. Drafts and confirmed debug steps keep their original actions. */
internal fun List<Action>.combineTouchTimeline(
    durationLimit: Long = if (Build.VERSION.SDK_INT >= 26) MAX_TOUCH_DURATION_MS else 60_000,
    strokeLimit: Int = if (Build.VERSION.SDK_INT >= 26) MAX_TOUCH_STROKES else 10,
    pauseDuration: (Pause) -> Long = { it.pauseDuration ?: 0 },
): List<Action> {
    val result = mutableListOf<Action>()
    var index = 0
    while (index < size) {
        val first = this[index]
        if (first !is Touch || !first.isComplete() || first.isRepeatInfinite || first.repeatCount != 1 || first.gesture == null) {
            result += first; index++; continue
        }
        val firstGesture = checkNotNull(first.gesture)
        var last = index
        var duration = firstGesture.durationMs
        var points = firstGesture.strokes.sumOf { it.points.size }
        val strokes = firstGesture.strokes.mapIndexed { id, stroke -> stroke.copy(id = id) }.toMutableList()
        while (last + 1 < size) {
            var next = last + 1
            val firstPause = next
            while (next < size && this[next] is Pause && this[next].isComplete()) next++
            val touch = getOrNull(next) as? Touch ?: break
            val gesture = touch.gesture ?: break
            if (touch.referenceWidth != first.referenceWidth || touch.referenceHeight != first.referenceHeight) break
            if (!touch.isComplete() || touch.isRepeatInfinite || touch.repeatCount != 1) break
            val offset = duration + (this[last] as Touch).repeatDelayMs +
                (firstPause until next).sumOf { pauseDuration(this[it] as Pause).coerceAtLeast(0) }
            val addedPoints = gesture.strokes.sumOf { it.points.size }
            if (offset + gesture.durationMs > durationLimit || strokes.size + gesture.strokes.size > strokeLimit ||
                points + addedPoints > MAX_TOUCH_POINTS) break
            gesture.strokes.forEach { stroke -> strokes += stroke.copy(id = strokes.size,
                points = stroke.points.map { it.copy(timeMs = it.timeMs + offset) }) }
            duration = offset + gesture.durationMs
            points += addedPoints
            last = next
        }
        result += if (last == index) first else first.copy(gesture = TouchGesture(strokes),
            repeatDelayMs = (this[last] as Touch).repeatDelayMs)
        index = last + 1
    }
    return result
}
