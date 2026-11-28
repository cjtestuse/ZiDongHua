package com.xm.zidonghua.core.base.gesture

import android.view.InputDevice
import android.view.MotionEvent

fun MotionEvent.touchFrame(historyIndex: Int? = null, absolute: Boolean = false): TouchFrame {
    val dx = if (absolute) rawX - x else 0f
    val dy = if (absolute) rawY - y else 0f
    return TouchFrame(historyIndex?.let(::getHistoricalEventTime) ?: eventTime,
        if (historyIndex == null) action else MotionEvent.ACTION_MOVE,
        (0 until pointerCount).map { i -> TouchPointer(getPointerId(i),
            (historyIndex?.let { getHistoricalX(i, it) } ?: getX(i)) + dx,
            (historyIndex?.let { getHistoricalY(i, it) } ?: getY(i)) + dy) })
}

fun TouchFrame.motionEvent(downTime: Long, eventTime: Long = timeMs): MotionEvent = MotionEvent.obtain(
    downTime, eventTime, action, pointers.size,
    Array(pointers.size) { i -> MotionEvent.PointerProperties().apply { id = pointers[i].id; toolType = MotionEvent.TOOL_TYPE_FINGER } },
    Array(pointers.size) { i -> MotionEvent.PointerCoords().apply { x = pointers[i].x; y = pointers[i].y; pressure = 1f; size = 1f } },
    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
)
