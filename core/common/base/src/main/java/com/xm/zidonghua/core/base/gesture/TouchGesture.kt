/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.core.base.gesture

import kotlinx.serialization.Serializable

/** Times are relative to the first DOWN. A stroke is one contact lifetime, not a hardware slot. */
@Serializable
data class TouchPoint(val timeMs: Long, val x: Float, val y: Float)

@Serializable
data class TouchStroke(val id: Int, val points: List<TouchPoint>) {
    val startMs get() = points.first().timeMs
    val endMs get() = points.last().timeMs
    fun at(time: Long): TouchPoint {
        val index = points.binarySearchBy(time) { it.timeMs }
        if (index >= 0) return points[index]
        val right = (-index - 1).coerceIn(0, points.lastIndex)
        val b = points[right]
        if (right == 0) return b.copy(timeMs = time)
        val a = points[right - 1]
        val fraction = ((time - a.timeMs).toFloat() / (b.timeMs - a.timeMs)).coerceIn(0f, 1f)
        return TouchPoint(time, a.x + (b.x - a.x) * fraction, a.y + (b.y - a.y) * fraction)
    }
}

@Serializable
data class TouchGesture(val strokes: List<TouchStroke>) {
    val durationMs get() = strokes.maxOfOrNull { it.points.lastOrNull()?.timeMs ?: 0 } ?: 0
    val maxPointers: Int get() {
        val changes = strokes.flatMap { listOf(it.startMs to 1, it.endMs to -1) }
            .sortedWith(compareBy<Pair<Long, Int>> { it.first }.thenBy { it.second })
        var active = 0
        var maximum = 0
        changes.forEach { active += it.second; maximum = maxOf(maximum, active) }
        return maximum
    }
    fun isValid(): Boolean = strokes.isNotEmpty() && strokes.size <= MAX_TOUCH_STROKES &&
        strokes.map { it.id }.distinct().size == strokes.size && strokes.all { stroke ->
            stroke.id >= 0 && stroke.points.size >= 2 && stroke.startMs >= 0 && stroke.endMs > stroke.startMs &&
                stroke.points.all { it.timeMs in 0..MAX_TOUCH_DURATION_MS && it.x.isFinite() && it.y.isFinite() && it.x >= 0 && it.y >= 0 } &&
                stroke.points.zipWithNext().all { (a, b) -> a.timeMs < b.timeMs }
        } && strokes.minOf { it.startMs } == 0L && strokes.sumOf { it.points.size } <= MAX_TOUCH_POINTS && maxPointers <= MAX_TOUCH_POINTERS

    fun transformed(offsetX: Float = 0f, offsetY: Float = 0f, speed: Float = 1f): TouchGesture {
        require(speed.isFinite() && speed in .1f..10f)
        return copy(strokes = strokes.map { stroke ->
            val points = stroke.points.map { it.copy(timeMs = (it.timeMs / speed).toLong(), x = it.x + offsetX, y = it.y + offsetY) }
                .fold(mutableListOf<TouchPoint>()) { result, point ->
                    if (result.lastOrNull()?.timeMs == point.timeMs) result[result.lastIndex] = point else result += point
                    result
                }
            stroke.copy(points = if (points.size == 1) points + points.first().copy(timeMs = points.first().timeMs + 1) else points)
        })
    }

    /** Conservative segment bounds keep injected touches out of an interactive overlay. */
    fun mayIntersect(left: Float, top: Float, right: Float, bottom: Float): Boolean =
        strokes.any { stroke -> stroke.points.zipWithNext().any { (a, b) ->
            minOf(a.x, b.x) <= right && maxOf(a.x, b.x) >= left &&
                minOf(a.y, b.y) <= bottom && maxOf(a.y, b.y) >= top
        } }
}

data class TouchPointer(val id: Int, val x: Float, val y: Float)
data class TouchFrame(val timeMs: Long, val action: Int, val pointers: List<TouchPointer>) {
    val maskedAction get() = action and 255
    val actionIndex get() = action shr 8
}

const val MAX_TOUCH_DURATION_MS = 1_800_000L
const val MAX_TOUCH_POINTERS = 10
const val MAX_TOUCH_STROKES = 10_000
const val MAX_TOUCH_POINTS = 150_000

/** The same collector consumes Android MotionEvents and the passive ADB pointer frames. */
class TouchGestureCollector {
    private val finished = mutableListOf<TouchStroke>()
    private val active = linkedMapOf<Int, Pair<Int, MutableList<TouchPoint>>>()
    private var origin = 0L
    private var lastTime = 0L
    private var nextId = 0
    private var count = 0
    var rejected = false
        private set
    val isCapturing get() = active.isNotEmpty()

    fun clear() { finished.clear(); active.clear(); count = 0; nextId = 0; rejected = false }

    fun accept(frame: TouchFrame): TouchGesture? {
        if (frame.maskedAction == 3) { clear(); return null }
        if (frame.maskedAction == 0) { clear(); origin = frame.timeMs; lastTime = origin }
        if (rejected || (active.isEmpty() && frame.maskedAction != 0)) return null
        if (frame.timeMs < lastTime || frame.timeMs - origin > MAX_TOUCH_DURATION_MS ||
            frame.pointers.size !in 1..MAX_TOUCH_POINTERS || frame.pointers.map { it.id }.distinct().size != frame.pointers.size ||
            frame.pointers.any { !it.x.isFinite() || !it.y.isFinite() || it.x < 0 || it.y < 0 }) return reject()
        lastTime = frame.timeMs
        // Kernel reports and batched Android samples may share a millisecond. Keep DOWN and
        // every following position instead of replacing them with the last sample in that ms.
        val rawTime = frame.timeMs - origin
        val sameTimeMovement = frame.pointers.any { p -> active[p.id]?.second?.lastOrNull()?.let {
            it.timeMs >= rawTime && (it.x != p.x || it.y != p.y)
        } == true }
        val sampleTime = maxOf(rawTime,
            (active.values.maxOfOrNull { it.second.lastOrNull()?.timeMs ?: 0 } ?: 0) + if (sameTimeMovement) 1 else 0)
        if (sampleTime > MAX_TOUCH_DURATION_MS) return reject()
        val changed = frame.pointers.getOrNull(frame.actionIndex) ?: return reject()
        if (frame.maskedAction == 0 || frame.maskedAction == 5) {
            if (changed.id in active || nextId == MAX_TOUCH_STROKES) return reject()
            active[changed.id] = nextId++ to mutableListOf()
        }
        if (frame.pointers.map { it.id }.toSet() != active.keys) return reject()
        frame.pointers.forEach { pointer ->
            val points = active.getValue(pointer.id).second
            val sample = TouchPoint(sampleTime, pointer.x, pointer.y)
            val previous = points.lastOrNull()
            // No input updates for a long interval means a held contact, not a slow drift
            // towards the next reported position. Keep that hold until the next update.
            if (previous != null && sample.timeMs - previous.timeMs > 250 &&
                (previous.x != sample.x || previous.y != sample.y)) {
                points += previous.copy(timeMs = sample.timeMs - 1)
                count++
            }
            if (previous != sample) { points += sample; count++ }
        }
        if (count > MAX_TOUCH_POINTS) return reject()
        if (frame.maskedAction == 1 || frame.maskedAction == 6) {
            val (id, points) = active.remove(changed.id) ?: return reject()
            if (points.size == 1) points += points.first().copy(timeMs = points.first().timeMs + 1)
            finished += TouchStroke(id, points.toList())
            if (frame.maskedAction == 1) {
                if (active.isNotEmpty()) return reject()
                return TouchGesture(finished.sortedBy { it.id }).also { clear() }
            }
        }
        return null
    }

    fun preview(): TouchGesture? = if (active.isEmpty()) null else TouchGesture(
        (finished + active.values.map { (id, points) -> TouchStroke(id, points.toList().let {
            if (it.size == 1) it + it.first().copy(timeMs = it.first().timeMs + 1) else it
        }) }).sortedBy { it.id },
    )

    /** Close a recording segment at pause/confirm without waiting for a held game finger to lift. */
    fun finish(timeMs: Long): TouchGesture? {
        if (active.isEmpty() || rejected) return null
        val end = (timeMs - origin).coerceAtMost(MAX_TOUCH_DURATION_MS)
        val result = TouchGesture((finished + active.values.map { (id, source) ->
            val last = source.last()
            val points = source + last.copy(timeMs = maxOf(end, last.timeMs + 1))
            TouchStroke(id, points)
        }).sortedBy { it.id })
        clear()
        return result.takeIf { it.isValid() }
    }

    private fun reject(): TouchGesture? { clear(); rejected = true; return null }
}

/** Ordered Android pointer transitions, with interpolation sampled at the display cadence. */
fun TouchGesture.frames(sampleIntervalMs: Long = 8L): Sequence<TouchFrame> = sequence {
    require(isValid() && sampleIntervalMs > 0)
    // Resample moving intervals only. A held contact needs no periodic MOVE heartbeat;
    // its DOWN/UP and other fingers' movement retain the same absolute timeline.
    val boundaries = buildSet {
        strokes.forEach { stroke ->
            stroke.points.forEach { add(it.timeMs) }
            stroke.points.zipWithNext().forEach { (a, b) ->
                if (a.x != b.x || a.y != b.y) {
                    val first = (a.timeMs / sampleIntervalMs + 1) * sampleIntervalMs
                    for (time in first until b.timeMs step sampleIntervalMs) add(time)
                }
            }
        }
    }.sorted()
    val strokesById = strokes.associateBy { it.id }
    val starts = strokes.groupBy { it.startMs }
    val active = linkedMapOf<Int, Int>()
    fun pointers(time: Long): List<TouchPointer> = active.map { (id, pointerId) ->
        val point = strokesById.getValue(id).at(time)
        TouchPointer(pointerId, point.x, point.y)
    }
    var previousTime = 0L
    for (time in boundaries) {
        val ending = active.keys.filter { strokesById.getValue(it).endMs == time }
        val starting = starts[time].orEmpty()
        // Android's pointer transitions do not update its MOVE history. Publish changed
        // positions first so a surviving finger cannot retain an old resampled coordinate.
        if ((ending.isNotEmpty() || starting.isNotEmpty()) && active.keys.any { id ->
            val stroke = strokesById.getValue(id); val a = stroke.at(previousTime); val b = stroke.at(time)
            a.x != b.x || a.y != b.y
        }) yield(TouchFrame(time, 2, pointers(time)))
        for (id in ending) {
            val index = active.keys.indexOf(id)
            yield(TouchFrame(time, if (active.size == 1) 1 else 6 or (index shl 8), pointers(time)))
            active.remove(id)
        }
        for (stroke in starting) {
            active[stroke.id] = (0 until MAX_TOUCH_POINTERS).first { it !in active.values }
            yield(TouchFrame(time, if (active.size == 1) 0 else 5 or ((active.size - 1) shl 8), pointers(time)))
        }
        if (ending.isEmpty() && starting.isEmpty() && active.isNotEmpty()) yield(TouchFrame(time, 2, pointers(time)))
        previousTime = time
    }
}
