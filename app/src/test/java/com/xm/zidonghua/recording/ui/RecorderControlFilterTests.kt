package com.xm.zidonghua.recording.ui

import com.xm.zidonghua.core.base.gesture.*
import org.junit.Assert.*
import org.junit.Test

class RecorderControlFilterTests {
    @Test fun `second finger pressing recorder pause is excluded without lifting game finger`() {
        val filter = RecorderControlFilter()
        val left = TouchPointer(0, 100f, 200f); val button = TouchPointer(1, 900f, 200f)
        val control = { p: TouchPointer -> p.x > 800 }
        assertEquals(0, filter.filter(TouchFrame(0, 0, listOf(left)), control)!!.action)
        val down = filter.filter(TouchFrame(100, 5 or (1 shl 8), listOf(left, button)), control)!!
        assertEquals(2, down.action); assertEquals(listOf(left), down.pointers)
        val up = filter.filter(TouchFrame(200, 6 or (1 shl 8), listOf(left, button)), control)!!
        assertEquals(2, up.action); assertEquals(listOf(left), up.pointers)
        assertEquals(1, filter.filter(TouchFrame(300, 1, listOf(left)), control)!!.action)
    }
    @Test fun `ordinary overlapping game touches retain their pointer transitions`() {
        val filter = RecorderControlFilter()
        val left = TouchPointer(0, 100f, 200f); val right = TouchPointer(1, 500f, 200f)
        filter.filter(TouchFrame(0, 0, listOf(left))) { false }
        val frame = TouchFrame(100, 5 or (1 shl 8), listOf(left, right))
        assertEquals(frame, filter.filter(frame) { false })
    }
}
