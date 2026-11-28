/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.core.ui.views.gesturerecord

import android.graphics.PointF
import android.view.MotionEvent
import com.xm.zidonghua.core.base.gesture.touchFrame


internal class GestureRecorder(private val onNewCapturedGesture: (RecordedGesture?, Boolean) -> Unit) {
    private val collector = com.xm.zidonghua.core.base.gesture.TouchGestureCollector()
    var previewEnabled = true
    private var startTime = 0L
    private var previewTime = 0L
    fun processEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) startTime = event.eventTime
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) { clearCapture(); return true }
        if (event.actionMasked == MotionEvent.ACTION_MOVE) for (i in 0 until event.historySize)
            collector.accept(event.touchFrame(i))
        val completed = collector.accept(event.touchFrame())
        if (completed == null && !previewEnabled && event.actionMasked != MotionEvent.ACTION_DOWN && !collector.rejected) return true
        if (completed == null && event.actionMasked == MotionEvent.ACTION_MOVE && event.eventTime - previewTime < 100 && !collector.rejected) return true
        previewTime = event.eventTime
        val gesture = completed ?: collector.preview()
        if (gesture != null) {
            val stroke = gesture.strokes.singleOrNull()
            val first = stroke?.points?.first()
            val isClick = stroke != null && gesture.durationMs < 60_000 && stroke.points.all {
                it.x == first!!.x && it.y == first.y
            }
            val result = if (isClick) RecordedGesture.Click(PointF(first!!.x, first.y), startTime,
                if (completed == null) startTime + gesture.durationMs else event.eventTime)
                else RecordedGesture.Touch(gesture, startTime, startTime + gesture.durationMs)
            onNewCapturedGesture(result, completed != null)
        } else if (collector.rejected) onNewCapturedGesture(null, false)
        return true
    }
    fun clearCapture() { collector.clear(); onNewCapturedGesture(null, false) }
    fun takeOpenGesture(timeMs: Long): RecordedGesture.Touch? = collector.finish(timeMs)?.let {
        RecordedGesture.Touch(it, startTime, startTime + it.durationMs)
    }
}
