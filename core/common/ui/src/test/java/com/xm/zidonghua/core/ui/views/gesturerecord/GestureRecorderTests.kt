package com.xm.zidonghua.core.ui.views.gesturerecord

import android.app.Application
import android.view.MotionEvent
import com.xm.zidonghua.core.base.gesture.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=Application::class)
class GestureRecorderTests {
    private val output=mutableListOf<Pair<RecordedGesture?,Boolean>>()
    private val recorder=GestureRecorder { gesture, finished -> output.add(gesture to finished) }
    private fun event(action:Int,time:Long,x:Float=100f,y:Float=200f) {
        val event=MotionEvent.obtain(1000,time,action,x,y,0)
        try { recorder.processEvent(event) } finally { event.recycle() }
    }
    @Test fun `simultaneous contacts and batched curved samples survive ordinary recording`() {
        fun feed(time: Long, action: Int, vararg pointers: TouchPointer): MotionEvent =
            TouchFrame(time, action, pointers.toList()).motionEvent(1000)
        val first = TouchPointer(0, 100f, 200f)
        val second = TouchPointer(1, 600f, 200f)
        val events = listOf(feed(1000, 0, first), feed(1010, 261, first, second),
            feed(1100, 2, first.copy(y = 400f), second.copy(y = 300f)).apply {
                addBatch(1200, arrayOf(
                    MotionEvent.PointerCoords().apply { x = 300f; y = 400f; pressure = 1f; size = 1f },
                    MotionEvent.PointerCoords().apply { x = 800f; y = 300f; pressure = 1f; size = 1f },
                ), 0)
            }, feed(1300, 6, first.copy(x = 300f, y = 400f), second.copy(x = 800f, y = 300f)),
            feed(1400, 1, second.copy(x = 900f, y = 300f)))
        events.forEach { try { recorder.processEvent(it) } finally { it.recycle() } }
        val gesture = (output.last().first as RecordedGesture.Touch).gesture
        assertEquals(2, gesture.maxPointers)
        assertEquals(300, gesture.strokes[0].endMs)
        assertEquals(400, gesture.strokes[1].endMs)
        assertTrue(gesture.strokes[0].points.any { it.timeMs == 100L && it.x == 100f && it.y == 400f })
        assertTrue(gesture.strokes[0].points.any { it.timeMs == 200L && it.x == 300f && it.y == 400f })
    }
    @Test fun `pausing an open passive hold saves it once and excludes future input`() {
        recorder.previewEnabled = false
        event(0, 1000); event(2, 1100, 300f, 200f)
        val gesture = requireNotNull(recorder.takeOpenGesture(71_500)).gesture
        assertEquals(70_500, gesture.durationMs)
        assertEquals(300f, gesture.strokes.single().points.last().x, 0f)
        assertNull(recorder.takeOpenGesture(71_600))
        event(1, 71_700)
        assertFalse(output.any { it.second })
    }
    @Test fun `click records absolute timeline and clamps zero duration`() {
        event(MotionEvent.ACTION_DOWN,1000);event(MotionEvent.ACTION_UP,1000)
        val click=output.last().first as RecordedGesture.Click
        assertTrue(output.last().second); assertEquals(1000,click.startTimeMs);assertEquals(1000,click.endTimeMs)
        assertEquals(1,click.durationMs);assertEquals(100f,click.position.x)
    }
    @Test fun `small joystick movements cannot be flattened into a stationary click`() {
        event(0, 1000); event(2, 1200, 105f, 205f); event(1, 1500, 110f, 210f)
        val gesture = (output.last().first as RecordedGesture.Touch).gesture
        assertTrue(gesture.strokes.single().points.any { it.timeMs == 200L && it.x == 105f && it.y == 205f })
        assertEquals(500, gesture.durationMs)
    }
    @Test fun `swipe records endpoints and gesture duration`() {
        event(MotionEvent.ACTION_DOWN,1000);event(MotionEvent.ACTION_MOVE,1200,200f,300f);event(MotionEvent.ACTION_UP,1450,400f,600f)
        val swipe=output.last().first as RecordedGesture.Touch
        assertEquals(450,swipe.durationMs);assertEquals(100f,swipe.gesture.strokes.first().points.first().x);assertEquals(400f,swipe.gesture.strokes.first().points.last().x);assertEquals(600f,swipe.gesture.strokes.first().points.last().y)
    }
    @Test fun `cancel clears capture and cannot emit a completed stale gesture`() {
        event(MotionEvent.ACTION_DOWN,1000);event(MotionEvent.ACTION_CANCEL,1100);event(MotionEvent.ACTION_UP,1200)
        assertNull(output.last().first);assertFalse(output.any { it.second })
    }
    @Test fun `recorded duration stays within Android stroke bounds`() {
        event(MotionEvent.ACTION_DOWN,1000);event(MotionEvent.ACTION_UP,100_000)
        assertEquals(99_000,output.last().first!!.durationMs)
    }
}
