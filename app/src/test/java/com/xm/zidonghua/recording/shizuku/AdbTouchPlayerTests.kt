package com.xm.zidonghua.recording.shizuku

import com.xm.zidonghua.core.base.gesture.*
import org.junit.Assert.*
import org.junit.Test

class AdbTouchPlayerTests {
    private val a = TouchPointer(0, 100f, 200f)
    private val b = TouchPointer(1, 600f, 200f)
    @Test fun `cancellation after either finger lifts includes only the survivors`() {
        assertEquals(listOf(b), TouchFrame(10, 6, listOf(a, b)).activeAfterDispatch()!!.pointers)
        assertEquals(listOf(a), TouchFrame(10, 262, listOf(a, b)).activeAfterDispatch()!!.pointers)
        assertNull(TouchFrame(20, 1, listOf(a)).activeAfterDispatch())
        assertNull(TouchFrame(20, 3, listOf(a, b)).activeAfterDispatch())
    }
    @Test fun `stationary frames may be skipped but changed contacts and paths cannot`() {
        val previous = TouchFrame(0, 2, listOf(a, b))
        assertTrue(TouchFrame(10, 2, listOf(a, b)).samePositionAs(previous))
        assertFalse(TouchFrame(10, 2, listOf(a.copy(x = 101f), b)).samePositionAs(previous))
        assertFalse(TouchFrame(10, 2, listOf(a)).samePositionAs(previous))
        assertFalse(previous.samePositionAs(null))
    }
}
