package com.xm.zidonghua.core.common.overlays.menu.implementation.common

import android.content.Context
import android.graphics.Point
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29])
class OverlayMenuMoveTouchEventHandlerTests {
    private val view=View(ApplicationProvider.getApplicationContext<Context>()).apply {
        layoutParams=WindowManager.LayoutParams().apply { x=100;y=200 }
    }
    private val positions=mutableListOf<Point>()
    private val handler=OverlayMenuMoveTouchEventHandler { positions+=Point(it) }
    private fun event(action:Int,x:Float,y:Float):Boolean {
        val event=MotionEvent.obtain(0,0,action,x,y,0)
        return try { handler.onTouchEvent(view,event) } finally { event.recycle() }
    }
    @Test fun `release commits the final raw coordinates even when move events stop early`() {
        assertTrue(event(MotionEvent.ACTION_DOWN,150f,250f))
        event(MotionEvent.ACTION_MOVE,200f,150f)
        assertEquals(Point(150,100),positions.last())
        assertTrue(event(MotionEvent.ACTION_UP,200f,0f))
        assertEquals(Point(150,-50),positions.last())
    }
    @Test fun `release without intermediate moves still reaches the requested destination`() {
        event(MotionEvent.ACTION_DOWN,150f,250f)
        event(MotionEvent.ACTION_UP,250f,350f)
        assertEquals(listOf(Point(200,300)),positions)
    }
    @Test fun `cancel consumes the gesture without moving to an unrelated cancel coordinate`() {
        event(MotionEvent.ACTION_DOWN,150f,250f)
        event(MotionEvent.ACTION_MOVE,200f,300f)
        assertTrue(event(MotionEvent.ACTION_CANCEL,0f,0f))
        assertEquals(listOf(Point(150,250)),positions)
    }
}
