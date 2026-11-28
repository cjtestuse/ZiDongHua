package com.xm.zidonghua.core.base.gesture

import org.junit.Assert.*
import org.junit.Test

class TouchGestureTests {
    @Test fun `same millisecond down and movement preserve both positions`() {
        val collector = TouchGestureCollector()
        collector.accept(TouchFrame(1000, 0, listOf(TouchPointer(0, 260f, 200f))))
        collector.accept(TouchFrame(1000, 2, listOf(TouchPointer(0, 300f, 200f))))
        val result = collector.accept(TouchFrame(1100, 1, listOf(TouchPointer(0, 300f, 200f))))!!
        assertEquals(listOf(p(0, 260f), p(1, 300f), p(100, 300f)), result.strokes.single().points)
        assertTrue(result.isValid())
    }
    @Test fun `long idle contact remains still until the next update`() {
        val collector = TouchGestureCollector()
        collector.accept(TouchFrame(1000, 0, listOf(TouchPointer(0, 300f, 200f))))
        collector.accept(TouchFrame(71000, 2, listOf(TouchPointer(0, 280f, 250f))))
        val result = collector.accept(TouchFrame(71010, 1, listOf(TouchPointer(0, 280f, 250f))))!!
        assertEquals(p(60_000, 300f), result.strokes.single().at(60_000))
        assertEquals(p(69_999, 300f), result.strokes.single().at(69_999))
        assertEquals(p(70_000, 280f, 250f), result.strokes.single().at(70_000))
        assertTrue(result.isValid())
    }
    @Test fun `changed position at primary lift is published to the MOVE history first`() {
        val gesture = TouchGesture(listOf(stroke(0, p(0), p(100)),
            stroke(1, p(10, 500f), p(99, 500f), p(100, 600f), p(150, 600f))))
        val frames = gesture.frames().filter { it.timeMs == 100L }.toList()
        assertEquals(listOf(2, 6), frames.map { it.maskedAction })
        assertEquals(600f, frames.first().pointers.last().x, 0f)
        val collector = TouchGestureCollector()
        val recorded = gesture.frames().mapNotNull(collector::accept).single()
        assertEquals(150L, recorded.durationMs)
        assertEquals(600f, recorded.strokes.last().points.last().x, 0f)
    }
    @Test fun `stop controls stay interactive only outside every contact trajectory`() {
        val gesture = TouchGesture(listOf(stroke(0, p(0, 300f), p(100, 600f)), stroke(1, p(10, 900f), p(90, 1000f))))
        assertFalse(gesture.mayIntersect(0f, 0f, 160f, 1000f))
        assertTrue(gesture.mayIntersect(430f, 180f, 470f, 220f))
        assertTrue(gesture.mayIntersect(920f, 180f, 930f, 220f))
    }
    private fun p(time: Long, x: Float = 100f, y: Float = 200f) = TouchPoint(time, x, y)
    private fun stroke(id: Int, vararg points: TouchPoint) = TouchStroke(id, points.toList())
    @Test fun `pinch retains simultaneous contacts and curved timestamped paths`() {
        val gesture = TouchGesture(listOf(stroke(0, p(0), p(200, 80f, 150f), p(500, 20f)),
            stroke(1, p(20, 300f), p(300, 350f), p(550, 400f))))
        val collector = TouchGestureCollector()
        val recorded = gesture.frames().mapNotNull(collector::accept).single()
        assertEquals(2, recorded.maxPointers)
        assertEquals(550, recorded.durationMs)
        assertEquals(p(200, 80f, 150f), recorded.strokes[0].at(200))
        assertTrue(recorded.isValid())
    }
    @Test fun `held left pointer survives right pointer releases and slot reuse`() {
        val gesture = TouchGesture(listOf(stroke(0, p(0), p(70_000, 110f)),
            stroke(1, p(1000, 400f), p(1050, 400f)), stroke(2, p(2000, 400f), p(2050, 400f)),
            stroke(3, p(3000, 400f), p(3500, 500f))))
        assertTrue(gesture.isValid())
        val collector = TouchGestureCollector()
        val result = gesture.frames(100).mapNotNull(collector::accept).single()
        assertEquals(4, result.strokes.size)
        assertEquals(70_000, result.strokes.first().endMs)
        assertEquals(2, result.maxPointers)
        assertEquals(2050, result.strokes[2].endMs)
    }
    @Test fun `different speeds and stationary sections retain their original times`() {
        val gesture = TouchGesture(listOf(stroke(0, p(0), p(100, 200f), p(700, 200f), p(1000, 300f))))
        assertEquals(200f, gesture.strokes[0].at(500).x, 0f)
        val changed = gesture.transformed(20f, -10f, 2f)
        assertEquals(500, changed.durationMs)
        assertEquals(220f, changed.strokes[0].at(250).x, 0f)
        assertEquals(190f, changed.strokes[0].at(250).y, 0f)
    }
    @Test fun `cancel and malformed pointer transitions cannot create stale macros`() {
        val collector = TouchGestureCollector()
        collector.accept(TouchFrame(1000, 0, listOf(TouchPointer(0, 1f, 2f))))
        collector.accept(TouchFrame(1010, 3, listOf(TouchPointer(0, 1f, 2f))))
        assertNull(collector.accept(TouchFrame(1020, 1, listOf(TouchPointer(0, 1f, 2f)))))
        collector.accept(TouchFrame(2000, 0, listOf(TouchPointer(0, 1f, 2f))))
        assertNull(collector.accept(TouchFrame(2010, 2, listOf(TouchPointer(1, 1f, 2f)))))
        assertTrue(collector.rejected)
    }
    @Test fun `validation rejects nonfinite coordinates backwards time and excess simultaneous contacts`() {
        assertFalse(TouchGesture(listOf(stroke(0, p(0), p(100, Float.NaN)))).isValid())
        assertFalse(TouchGesture(listOf(stroke(0, p(100), p(0)))).isValid())
        assertFalse(TouchGesture((0..10).map { stroke(it, p(0), p(100)) }).isValid())
    }
    @Test fun `same-time replacements release old pointer before reusing its id`() {
        val gesture = TouchGesture(listOf(stroke(0, p(0), p(300)), stroke(1, p(100, 500f), p(200, 500f)), stroke(2, p(200, 600f), p(250, 600f))))
        val at200 = gesture.frames(100).filter { it.timeMs == 200L }.toList()
        assertEquals(listOf(6, 5), at200.map { it.maskedAction })
        assertEquals(1, at200.last().pointers.last().id)
    }
    @Test fun `long stationary hold has no synthetic periodic move frames`() {
        val hold = TouchGesture(listOf(TouchStroke(0,listOf(
            TouchPoint(0,100f,200f),TouchPoint(MAX_TOUCH_DURATION_MS,100f,200f)))))
        val frames=hold.frames().toList()
        assertEquals(listOf(0,1),frames.map { it.maskedAction })
        assertEquals(listOf(0L,MAX_TOUCH_DURATION_MS),frames.map { it.timeMs })
    }
    @Test fun `held finger remains down while another finger moves at the original cadence`() {
        val gesture=TouchGesture(listOf(
            TouchStroke(0,listOf(TouchPoint(0,10f,20f),TouchPoint(1000,10f,20f))),
            TouchStroke(1,listOf(TouchPoint(200,100f,100f),TouchPoint(600,500f,100f)))))
        val frames=gesture.frames().toList()
        val middle=frames.single { it.timeMs==400L }
        assertEquals(2,middle.pointers.size)
        assertEquals(10f,middle.pointers[0].x)
        assertEquals(300f,middle.pointers[1].x)
        assertEquals(200L,frames.single { it.maskedAction==5 }.timeMs)
        assertEquals(600L,frames.last { it.maskedAction==6 }.timeMs)
        assertEquals(1000L,frames.last().timeMs)
    }

}
