package com.xm.zidonghua.core.common.actions.gesture

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import com.xm.zidonghua.core.base.gesture.*
import kotlinx.coroutines.*
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A single owner coordinates all fingers; continued strokes never become independent clicks. */
internal suspend fun replayTouchGesture(
    gesture: TouchGesture,
    dispatch: suspend (GestureDescription) -> Boolean,
): Boolean = replayTouchGestureTimed(gesture, android.os.SystemClock::uptimeMillis, dispatch)

internal suspend fun replayTouchGestureTimed(
    gesture: TouchGesture,
    now: () -> Long,
    dispatch: suspend (GestureDescription) -> Boolean,
): Boolean {
    require(gesture.isValid())
    if (android.os.Build.VERSION.SDK_INT < 26) {
        if (gesture.durationMs > GestureDescription.getMaxGestureDuration() || gesture.strokes.size > GestureDescription.getMaxStrokeCount()) return false
        val builder = GestureDescription.Builder()
        gesture.strokes.forEach { stroke ->
            val path = Path().apply { stroke.points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
            builder.addStroke(GestureDescription.StrokeDescription(path, stroke.startMs, stroke.endMs - stroke.startMs))
        }
        return dispatch(builder.build())
    }
    val boundaries = touchPlaybackBoundaries(gesture)
    val continuing = mutableMapOf<Int, GestureDescription.StrokeDescription>()
    val origin = now()
    suspend fun waitUntil(time: Long) { delay((origin + time - now()).coerceAtLeast(0)) }
    try {
        for ((begin, end) in boundaries.zipWithNext()) {
            currentCoroutineContext().ensureActive()
            waitUntil(begin)
            // A stalled dispatcher must not compress seconds of later contacts into
            // millisecond taps to catch up. Fail and release the retained contacts,
            // matching the bounded lateness policy of the shell input player.
            if (now() - origin - begin >= 2_000L) return false
            val active = gesture.strokes.filter { it.startMs < end && it.endMs > begin }
            // A stationary continued path emits no events: Android rejects an empty sequence.
            // Keep the already-down contacts and continue their last dispatched descriptions
            // when a contact moves, joins or lifts. No synthetic motion is needed.
            if (active.isNotEmpty() && active.all { stroke ->
                    stroke.id in continuing && stroke.endMs > end &&
                        stroke.at(begin).let { first ->
                            val last = stroke.at(end)
                            val firstInside = stroke.points.binarySearchBy(begin) { it.timeMs }.let { if (it >= 0) it + 1 else -it - 1 }
                            val firstOutside = stroke.points.binarySearchBy(end) { it.timeMs }.let { if (it >= 0) it + 1 else -it - 1 }
                            first.samePixel(last) && stroke.points.subList(firstInside, firstOutside).all { first.samePixel(it) }
                        }
                }) {
                waitUntil(end)
                continue
            }
            val hasNewContact = continuing.isNotEmpty() && active.any { it.id !in continuing }
            val remaining = (origin + end - now()).coerceAtLeast(if (hasNewContact) 2L else 1L)
            val builder = GestureDescription.Builder()
            val next = mutableMapOf<Int, GestureDescription.StrokeDescription>()
            var added = 0
            for (stroke in active) {
                val start = maxOf(begin, stroke.startMs)
                val finish = minOf(end, stroke.endMs)
                val from = stroke.at(start)
                val path = Path().apply {
                    // Android's accessibility generator rounds coordinates to whole pixels.
                    // Quantize before building paths so subpixel-only segments are treated as
                    // holds and the first sample exactly matches the preceding endpoint.
                    moveTo(from.x.roundToInt().toFloat(), from.y.roundToInt().toFloat())
                    val firstInside = stroke.points.binarySearchBy(start) { it.timeMs }.let { if (it >= 0) it + 1 else -it - 1 }
                    val firstOutside = stroke.points.binarySearchBy(finish) { it.timeMs }.let { if (it >= 0) it else -it - 1 }
                    stroke.points.subList(firstInside, firstOutside).forEach { lineTo(it.x.roundToInt().toFloat(), it.y.roundToInt().toFloat()) }
                    val to = stroke.at(finish)
                    lineTo(to.x.roundToInt().toFloat(), to.y.roundToInt().toFloat())
                }
                val continues = finish < stroke.endMs
                val previous = continuing[stroke.id]
                // The first sample of a continuation must contain only the old contacts.
                // Joining one millisecond later satisfies Android's continuation validation.
                val offset = if (previous == null && hasNewContact) 1L else 0L
                val description = previous?.continueStroke(path, 0, remaining, continues)
                    ?: GestureDescription.StrokeDescription(path, offset, remaining - offset, continues)
                builder.addStroke(description)
                if (continues) next[stroke.id] = description
                added++
            }
            if (added == 0) waitUntil(end)
            else {
                // Remember the in-flight contacts too, so cancellation releases them.
                continuing.clear(); continuing.putAll(next)
                if (!dispatch(builder.build())) return false
                // A stationary hold can complete its callback at DOWN rather than at duration.
                // Use one clock for waits and compensate callback overhead in later segments.
                waitUntil(end)
            }
        }
        return true
    } finally {
        if (continuing.isNotEmpty()) withContext(NonCancellable + Dispatchers.Main.immediate) {
            val release = GestureDescription.Builder()
            continuing.values.forEach { previous ->
                val measure = android.graphics.PathMeasure(previous.path, false)
                val point = FloatArray(2)
                val path = if (measure.length > 0 && measure.getPosTan(measure.length, point, null))
                    Path().apply { moveTo(point[0], point[1]) } else previous.path
                release.addStroke(previous.continueStroke(path, 0, 1, false))
            }
            runCatching { dispatch(release.build()) }
        }
    }
}

private fun TouchPoint.samePixel(other: TouchPoint): Boolean =
    x.roundToInt() == other.x.roundToInt() && y.roundToInt() == other.y.roundToInt()

/** Keep significant changes in velocity, turns and pauses, while avoiding a Binder call per raw sample. */
internal fun touchPlaybackBoundaries(gesture: TouchGesture): List<Long> {
    val times = sortedSetOf(0L, gesture.durationMs)
    gesture.strokes.forEach { stroke ->
        times += stroke.startMs; times += stroke.endMs
        for (chunk in stroke.points.chunked(128)) {
            times += chunk.first().timeMs; times += chunk.last().timeMs
            val pending = ArrayDeque<Pair<Int, Int>>()
            pending.add(0 to chunk.lastIndex)
            while (pending.isNotEmpty()) {
                val (first, last) = pending.removeLast()
                if (last - first < 2) continue
                val a = chunk[first]; val b = chunk[last]
                var worst = -1; var error = 3f
                for (i in first + 1 until last) {
                    val p = chunk[i]
                    val fraction = (p.timeMs - a.timeMs).toFloat() / (b.timeMs - a.timeMs)
                    val distance = hypot(p.x - a.x - (b.x - a.x) * fraction, p.y - a.y - (b.y - a.y) * fraction)
                    if (distance > error) { error = distance; worst = i }
                }
                if (worst >= 0) { times += chunk[worst].timeMs; pending.add(first to worst); pending.add(worst to last) }
            }
        }
    }
    // System gesture duration is bounded, even for an unmoving joystick held for minutes.
    times += (0L..gesture.durationMs step 250L)
    return times.toList()
}

interface TouchGestureInjector {
    /** Reuse the shell worker across consecutive steps without changing their recorded spacing. */
    suspend fun beginSession() {}
    suspend fun endSession() {}
    fun isAvailable(): Boolean
    suspend fun replay(gesture: TouchGesture): Boolean
}
