package com.xm.zidonghua.recording.ui

import com.xm.zidonghua.core.base.gesture.*
import org.junit.Assert.*
import org.junit.Test

class SingleTouchRecordingSessionTests {
    private fun frame(t: Long, action: Int, vararg p: TouchPointer) = TouchFrame(t, action, p.toList())
    private val left = TouchPointer(0, 100f, 200f)
    private val right = TouchPointer(1, 500f, 200f)
    private fun started() = SingleTouchRecordingSession().apply { assertTrue(start()); ready() }

    @Test fun `preparation and events while starting do not enter the gesture`() {
        val session = SingleTouchRecordingSession()
        assertNull(session.accept(frame(100,0,left)))
        assertTrue(session.start()); assertFalse(session.start())
        assertNull(session.accept(frame(200,0,left)))
        session.ready()
        assertNull(session.accept(frame(9000,1,left))) // Record button's UP has no DOWN.
        assertNull(session.accept(frame(10000,0,left)))
        val gesture = checkNotNull(session.accept(frame(10200,1,left)))
        assertEquals(200L,gesture.durationMs)
        assertEquals(0L,gesture.strokes.single().startMs)
    }
    @Test fun `pinch ends only after the last finger lifts and preserves both trajectories`() {
        val session = started()
        assertNull(session.accept(frame(100,0,left)))
        assertNull(session.accept(frame(110,5 or (1 shl 8),left,right)))
        assertNull(session.accept(frame(200,2,left.copy(x=50f),right.copy(x=550f))))
        assertNull(session.accept(frame(210,6 or (1 shl 8),left.copy(x=50f),right.copy(x=550f))))
        val gesture = checkNotNull(session.accept(frame(220,1,left.copy(x=50f))))
        assertEquals(2,gesture.maxPointers); assertEquals(2,gesture.strokes.size)
        assertEquals(120L,gesture.durationMs); assertTrue(gesture.isValid())
        assertEquals(SingleTouchRecordingSession.State.FINISHING,session.state)
        assertNull(session.accept(frame(300,0,left)))
        assertNull(session.accept(frame(350,1,left)))
    }
    @Test fun `one held finger and repeated taps by the other are a single step`() {
        val session = started()
        session.accept(frame(100,0,left))
        for (t in listOf(200L,400L)) {
            assertNull(session.accept(frame(t,5 or (1 shl 8),left,right)))
            assertNull(session.accept(frame(t+50,6 or (1 shl 8),left,right)))
        }
        val gesture = checkNotNull(session.accept(frame(800,1,left)))
        assertEquals(3,gesture.strokes.size); assertEquals(2,gesture.maxPointers)
        assertEquals(700L,gesture.durationMs)
        assertTrue(gesture.strokes.first().points.all { it.x == left.x && it.y == left.y })
    }
    @Test fun `cancellation discards partial input and ignores late callbacks`() {
        val session = started(); session.accept(frame(100,0,left));session.close()
        assertNull(session.accept(frame(200,1,left)))
        assertFalse(session.start()); session.ready();session.reset()
        assertEquals(SingleTouchRecordingSession.State.CLOSED,session.state)
    }
    @Test fun `retry after rotation discards old points and starts with a fresh clock`() {
        val session=started();session.accept(frame(100,0,left));session.reset()
        assertNull(session.accept(frame(200,1,left)))
        session.start();session.ready();session.accept(frame(20000,0,right))
        val gesture=checkNotNull(session.accept(frame(20100,1,right)))
        assertEquals(100L,gesture.durationMs);assertEquals(right.x,gesture.strokes.single().points.first().x)
    }
}
