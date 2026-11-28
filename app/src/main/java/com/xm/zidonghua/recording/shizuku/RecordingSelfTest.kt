/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.recording.shizuku

import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.base.gesture.*
import kotlin.math.abs
import kotlin.math.hypot

internal enum class SelfTestStage { READY, TAP, SWIPE, PINCH, HOLD, PASSED, FAILED }
internal enum class SelfTestFailure { NO_CAPTURE, COORDINATES, TIMING, INCOMPLETE_GESTURE }
internal data class SelfTestPoint(val x: Float, val y: Float)
internal data class SelfTestSample(val timeMs: Long, val action: Int, val point: SelfTestPoint, val pointers: List<TouchPointer>? = null)

/** Compare actual application input with the passive recorder; samples live only in this test. */
internal class RecordingSelfTest(
    val tap: SelfTestPoint,
    val swipeStart: SelfTestPoint,
    val swipeEnd: SelfTestPoint,
    private val targetRadius: Float,
    private val coordinateTolerance: Float,
) {
    var stage = SelfTestStage.READY
        private set
    var failure: SelfTestFailure? = null
        private set
    var waitingForCapture = false
        private set
    var needsGestureRetry = false
        private set
    private var phaseStartMs = 0L
    private val local = GestureReader()
    private val recorded = GestureReader()
    private var pending: List<SelfTestSample>? = null
    private val captured = ArrayDeque<List<SelfTestSample>>()

    fun begin(timeMs: Long) {
        check(stage == SelfTestStage.READY)
        phaseStartMs = timeMs
        stage = SelfTestStage.TAP
        logStage()
    }

    fun onLocal(sample: SelfTestSample) {
        if (stage !in ACTIVE_SELF_TEST_STAGES || waitingForCapture) return
        if (sample.action and 255 == RawTouchParser.DOWN) needsGestureRetry = false
        if (sample.action and 255 == RawTouchParser.CANCEL) needsGestureRetry = true
        val gesture = local.accept(sample) ?: return
        val start = gesture.first().point
        val end = gesture.last().point
        val duration = gesture.last().timeMs - gesture.first().timeMs
        val valid = when (stage) {
            SelfTestStage.TAP -> near(start, tap, targetRadius) && near(end, tap, targetRadius) &&
                duration in 0..1200 && gesture.all { near(it.point, start, coordinateTolerance) }
            SelfTestStage.SWIPE -> near(start, swipeStart, targetRadius) && near(end, swipeEnd, targetRadius) &&
                duration in 1..5000 && gesture.any { it.action == RawTouchParser.MOVE }
            SelfTestStage.PINCH -> validatePinch(gesture)
            SelfTestStage.HOLD -> validateHold(gesture)
            else -> false
        }
        if (!valid) { needsGestureRetry = true; return }
        pending = gesture
        waitingForCapture = true
        match()
    }

    fun onRecorded(sample: SelfTestSample) {
        if (stage !in ACTIVE_SELF_TEST_STAGES || sample.timeMs < phaseStartMs) return
        val gesture = recorded.accept(sample) ?: return
        if (captured.size == 8) captured.removeFirst()
        captured.addLast(gesture)
        match()
    }

    /** Called after a real, valid gesture has waited for its recording counterpart. */
    fun captureTimedOut() {
        val actual = pending ?: return
        fail(if (captured.any {
            near(it.first().point, actual.first().point, coordinateTolerance) &&
                near(it.last().point, actual.last().point, coordinateTolerance)
        }) SelfTestFailure.TIMING else SelfTestFailure.NO_CAPTURE)
    }

    private fun match() {
        val actual = pending ?: return
        val observed = captured.filter { it.last().timeMs >= actual.first().timeMs }
            .minByOrNull { abs(it.first().timeMs - actual.first().timeMs) } ?: return
        if (abs(observed.first().timeMs - actual.first().timeMs) > 100) return
        if (abs(observed.last().timeMs - actual.last().timeMs) > 150) { fail(SelfTestFailure.TIMING); return }
        if (stage == SelfTestStage.PINCH || stage == SelfTestStage.HOLD) {
            val a = timeline(actual); val b = timeline(observed)
            if (a == null || b == null || a.strokes.size != b.strokes.size || a.maxPointers != b.maxPointers) {
                fail(SelfTestFailure.INCOMPLETE_GESTURE); return
            }
            val remaining = b.strokes.toMutableList()
            for (stroke in a.strokes) {
                val peer = remaining.minByOrNull { abs(it.startMs - stroke.startMs) +
                    hypot(it.points.first().x - stroke.points.first().x, it.points.first().y - stroke.points.first().y).toLong() }
                    ?: run { fail(SelfTestFailure.INCOMPLETE_GESTURE); return }
                remaining.remove(peer)
                if (abs(stroke.startMs - peer.startMs) > 100 || abs(stroke.endMs - peer.endMs) > 150) { fail(SelfTestFailure.TIMING); return }
                if (!matchingStroke(stroke, peer) || !matchingStroke(peer, stroke)) { fail(SelfTestFailure.COORDINATES); return }
            }
        } else {
        if (!near(actual.first().point, observed.first().point, coordinateTolerance) ||
            !near(actual.last().point, observed.last().point, coordinateTolerance) ||
            !samePath(actual, observed) || !samePath(observed, actual)) {
            fail(SelfTestFailure.COORDINATES); return
        }
        if (stage == SelfTestStage.SWIPE && observed.none { it.action == RawTouchParser.MOVE }) {
            fail(SelfTestFailure.INCOMPLETE_GESTURE); return
        }
        }
        phaseStartMs = maxOf(actual.last().timeMs, observed.last().timeMs)
        stage = when (stage) { SelfTestStage.TAP -> SelfTestStage.SWIPE; SelfTestStage.SWIPE -> SelfTestStage.PINCH; SelfTestStage.PINCH -> SelfTestStage.HOLD; else -> SelfTestStage.PASSED }
        logStage()
        waitingForCapture = false
        pending = null
        captured.clear()
        local.clear(); recorded.clear()
    }

    private fun timeline(samples: List<SelfTestSample>): TouchGesture? {
        val collector = TouchGestureCollector()
        return samples.mapNotNull { sample -> collector.accept(TouchFrame(sample.timeMs, sample.action,
            sample.pointers ?: listOf(TouchPointer(0, sample.point.x, sample.point.y)))) }.lastOrNull()
    }
    private fun matchingStroke(a: TouchStroke, b: TouchStroke): Boolean = a.points.all { p ->
        val q = b.at(p.timeMs.coerceIn(b.startMs, b.endMs))
        hypot(p.x - q.x, p.y - q.y) <= coordinateTolerance
    }
    private fun validatePinch(samples: List<SelfTestSample>): Boolean {
        val gesture = timeline(samples) ?: return false
        if (gesture.maxPointers != 2 || gesture.strokes.size != 2) return false
        val strokes = gesture.strokes.sortedBy { it.points.first().x }
        val width = swipeEnd.x - swipeStart.x
        return strokes.zip(listOf(swipeStart.x + width * .27f to swipeStart.x, swipeStart.x + width * .73f to swipeEnd.x)).all { (stroke, targets) ->
            near(SelfTestPoint(stroke.points.first().x, stroke.points.first().y), SelfTestPoint(targets.first, swipeStart.y), targetRadius) &&
                near(SelfTestPoint(stroke.points.last().x, stroke.points.last().y), SelfTestPoint(targets.second, swipeStart.y), targetRadius) &&
                stroke.endMs - stroke.startMs in 1..10_000
        }
    }
    private fun validateHold(samples: List<SelfTestSample>): Boolean {
        val gesture = timeline(samples) ?: return false
        if (gesture.maxPointers != 2 || gesture.strokes.size < 3) return false
        val held = gesture.strokes.first()
        if (held.startMs != 0L || held.endMs != gesture.durationMs || held.points.any { !near(SelfTestPoint(it.x, it.y), swipeStart, targetRadius) }) return false
        return gesture.strokes.drop(1).all { stroke -> stroke.startMs > held.startMs && stroke.endMs < held.endMs &&
            stroke.endMs - stroke.startMs <= 1200 && stroke.points.all { near(SelfTestPoint(it.x, it.y), swipeEnd, targetRadius) } }
    }

    private fun logStage() = DiagnosticLog.record(DiagnosticEvent.PERMISSION_STATE, mapOf(
        DiagnosticMetric.OPERATION to DiagnosticOperation.SHIZUKU_CHECK.code, DiagnosticMetric.INDEX to stage.ordinal.toLong(),
        DiagnosticMetric.REASON to (failure?.ordinal?.toLong() ?: -1L)))

    private fun fail(reason: SelfTestFailure) {
        failure = reason
        stage = SelfTestStage.FAILED
        logStage()
        waitingForCapture = false
        pending = null
        captured.clear()
        local.clear(); recorded.clear()
    }

    private fun samePath(points: List<SelfTestSample>, path: List<SelfTestSample>): Boolean = points.all { sample ->
        path.zipWithNext().any { (a, b) ->
            val dx = b.point.x - a.point.x
            val dy = b.point.y - a.point.y
            val lengthSquared = dx * dx + dy * dy
            val t = if (lengthSquared == 0f) 0f else
                (((sample.point.x - a.point.x) * dx + (sample.point.y - a.point.y) * dy) / lengthSquared).coerceIn(0f, 1f)
            near(sample.point, SelfTestPoint(a.point.x + t * dx, a.point.y + t * dy), coordinateTolerance)
        }
    }

    private fun near(a: SelfTestPoint, b: SelfTestPoint, distance: Float) = hypot(a.x - b.x, a.y - b.y) <= distance

    private class GestureReader {
        private val samples = mutableListOf<SelfTestSample>()
        fun accept(sample: SelfTestSample): List<SelfTestSample>? {
            when (sample.action and 255) {
                RawTouchParser.DOWN -> { clear(); samples += sample }
                RawTouchParser.MOVE, RawTouchParser.UP, RawTouchParser.POINTER_DOWN, RawTouchParser.POINTER_UP -> {
                    if (samples.isEmpty()) return null
                    if (sample.timeMs < samples.last().timeMs) { clear(); return null }
                    if (samples.size == 4096) { clear(); return null }
                    samples += sample
                    if (sample.action == RawTouchParser.UP) return samples.toList().also { clear() }
                }
                RawTouchParser.CANCEL -> clear()
            }
            return null
        }
        fun clear() { samples.clear() }
    }
}

internal val ACTIVE_SELF_TEST_STAGES = setOf(SelfTestStage.TAP, SelfTestStage.SWIPE, SelfTestStage.PINCH, SelfTestStage.HOLD)
