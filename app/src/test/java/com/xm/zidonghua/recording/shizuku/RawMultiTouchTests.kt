package com.xm.zidonghua.recording.shizuku

import com.xm.zidonghua.core.base.gesture.*
import org.junit.Assert.*
import org.junit.Test

class RawMultiTouchTests {
    private fun record(protocol: RawTouchProtocol, gesture: TouchGesture): TouchGesture {
        val path = "/dev/input/event7"
        val parser = RawTouchParser(listOf(RawTouchDevice(path, RawAxis(0, 0, 999), RawAxis(0, 0, 1999), 0, protocol)), 1000, 2000, 0)
        val collector = TouchGestureCollector()
        val completed = mutableListOf<TouchGesture>()
        val tracking = mutableMapOf<Int, Int>()
        var nextTracking = 1
        var time = 0L
        fun send(type: String, code: String, value: Int) {
            val line = "[ ${10 + time / 1000.0}] $path: $type $code ${value.toUInt().toString(16).padStart(8, '0')}"
            parser.processFrames(line).forEach { frame ->
                collector.accept(TouchFrame(frame.timeMs, frame.action, frame.pointers.map { TouchPointer(it.id, it.x, it.y) }))?.let(completed::add)
            }
        }
        for (frame in gesture.frames(25)) {
            time = frame.timeMs
            val changed = frame.pointers[frame.actionIndex].id
            if (frame.maskedAction == 0 || frame.maskedAction == 5) tracking[changed] = nextTracking++
            if (protocol == RawTouchProtocol.TYPE_B) {
                frame.pointers.forEach { p ->
                    send("EV_ABS", "ABS_MT_SLOT", p.id)
                    send("EV_ABS", "ABS_MT_TRACKING_ID", if (frame.maskedAction in listOf(1, 6) && p.id == changed) -1 else tracking.getValue(p.id))
                    send("EV_ABS", "ABS_MT_POSITION_X", p.x.toInt()); send("EV_ABS", "ABS_MT_POSITION_Y", p.y.toInt())
                }
            } else {
                frame.pointers.filterNot { frame.maskedAction in listOf(1, 6) && it.id == changed }.forEach { p ->
                    send("EV_ABS", "ABS_MT_TRACKING_ID", tracking.getValue(p.id))
                    send("EV_ABS", "ABS_MT_POSITION_X", p.x.toInt()); send("EV_ABS", "ABS_MT_POSITION_Y", p.y.toInt())
                    send("EV_SYN", "SYN_MT_REPORT", 0)
                }
                if (frame.maskedAction == 1) send("EV_SYN", "SYN_MT_REPORT", 0)
            }
            send("EV_SYN", "SYN_REPORT", 0)
            if (frame.maskedAction in listOf(1, 6)) tracking.remove(changed)
        }
        return completed.single()
    }
    private fun p(t: Long, x: Float, y: Float = 500f) = TouchPoint(t, x, y)
    @Test fun `both protocols record pinch and rotation without cancelling the gesture`() {
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(p(0, 300f), p(500, 200f, 400f), p(1000, 100f))),
            TouchStroke(1, listOf(p(100, 700f), p(500, 800f, 600f), p(1100, 900f)))))
        for (protocol in RawTouchProtocol.entries) {
            val recorded = record(protocol, gesture)
            assertTrue(recorded.isValid()); assertEquals(2, recorded.maxPointers); assertEquals(2, recorded.strokes.size)
            assertEquals(1100, recorded.durationMs)
            assertEquals(400f, recorded.strokes.first().at(500).y, 1f)
        }
    }
    @Test fun `both protocols keep left held across repeated right taps and curved movement`() {
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(p(0, 100f), p(1000, 120f), p(5000, 100f))),
            TouchStroke(1, listOf(p(500, 700f), p(600, 700f))), TouchStroke(2, listOf(p(1000, 700f), p(1100, 700f))),
            TouchStroke(3, listOf(p(1500, 700f), p(1700, 850f, 600f), p(2000, 800f, 800f)))))
        for (protocol in RawTouchProtocol.entries) {
            val recorded = record(protocol, gesture)
            assertEquals(4, recorded.strokes.size); assertEquals(5000, recorded.strokes.first().endMs)
            assertEquals(2, recorded.maxPointers); assertEquals(600f, recorded.strokes.last().at(1700).y, 1f)
        }
    }
    @Test fun `first finger may lift while the other continues moving`() {
        val gesture = TouchGesture(listOf(TouchStroke(0, listOf(p(0, 100f), p(500, 200f))),
            TouchStroke(1, listOf(p(100, 700f), p(800, 850f)))))
        for (protocol in RawTouchProtocol.entries) assertEquals(800, record(protocol, gesture).strokes.last().endMs)
    }
}
