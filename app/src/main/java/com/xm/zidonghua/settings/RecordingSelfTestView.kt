/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.xm.zidonghua.core.base.gesture.touchFrame
import com.xm.zidonghua.R
import com.xm.zidonghua.recording.shizuku.*
import com.google.android.material.color.MaterialColors
import kotlin.math.min

/** A normal application view: Android responds to touch while Shizuku independently observes it. */
internal class RecordingSelfTestView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var onSample: ((SelfTestSample) -> Unit)? = null
    var stage = SelfTestStage.READY
        set(value) {
            field = value
            if (value !in ACTIVE_SELF_TEST_STAGES) { blocked = false; touching = false }
            invalidate()
        }
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private val onPrimary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimary)
    private val outline = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutline)
    private val surface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceVariant)
    private var blocked = false
    private var touching = false

    init { isClickable = true; isFocusable = true }

    private fun point(x: Float) = SelfTestPoint(width * x, height * .5f)
    private val radius get() = min(42 * density, min(width, height) * .2f)

    fun newTest(): RecordingSelfTest {
        val location = IntArray(2).also(::getLocationOnScreen)
        fun absolute(point: SelfTestPoint) = SelfTestPoint(point.x + location[0], point.y + location[1])
        return RecordingSelfTest(absolute(point(.5f)), absolute(point(.18f)), absolute(point(.82f)), radius, 12 * density)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color = surface
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 20 * density, 20 * density, paint)
        if (stage !in ACTIVE_SELF_TEST_STAGES) return
        val start = point(if (stage == SelfTestStage.TAP) .5f else .18f)
        if (stage == SelfTestStage.PINCH) {
            drawTarget(canvas, point(.3528f), context.getString(R.string.shizuku_self_test_begin_target))
            drawTarget(canvas, point(.6472f), context.getString(R.string.shizuku_self_test_begin_target))
            drawTarget(canvas, point(.18f), context.getString(R.string.shizuku_self_test_end))
            drawTarget(canvas, point(.82f), context.getString(R.string.shizuku_self_test_end))
            return
        }
        if (stage == SelfTestStage.HOLD) {
            drawTarget(canvas, point(.18f), context.getString(R.string.shizuku_self_test_begin_target))
            drawTarget(canvas, point(.82f), context.getString(R.string.shizuku_self_test_tap_target))
            return
        }
        if (stage == SelfTestStage.SWIPE) {
            val end = point(.82f)
            paint.color = outline; paint.strokeWidth = 3 * density
            canvas.drawLine(start.x, start.y, end.x, end.y, paint)
            drawTarget(canvas, end, context.getString(R.string.shizuku_self_test_end))
        }
        drawTarget(canvas, start, context.getString(if (stage == SelfTestStage.TAP) R.string.shizuku_self_test_tap_target else R.string.shizuku_self_test_begin_target))
    }

    private fun drawTarget(canvas: Canvas, point: SelfTestPoint, label: String) {
        paint.color = primary; paint.alpha = if (touching) 180 else 255
        // Four pinch targets must remain separate on narrow phone displays.
        val visibleRadius = if (stage == SelfTestStage.PINCH) min(radius, width * .075f) else radius
        canvas.drawCircle(point.x, point.y, visibleRadius, paint)
        paint.alpha = 255; paint.color = onPrimary; paint.textSize = 14 * resources.displayMetrics.scaledDensity; paint.textAlign = Paint.Align.CENTER
        canvas.drawText(label, point.x, point.y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (stage !in ACTIVE_SELF_TEST_STAGES) return true
        if ((stage == SelfTestStage.TAP || stage == SelfTestStage.SWIPE) && (event.pointerCount > 1 || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN)) {
            if (!blocked) onSample?.invoke(SelfTestSample(event.eventTime, RawTouchParser.CANCEL, SelfTestPoint(event.rawX, event.rawY)))
            blocked = true; touching = false; invalidate(); return true
        }
        if (blocked) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) blocked = false
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            val offsetX = event.rawX - event.x
            val offsetY = event.rawY - event.y
            for (index in 0 until event.historySize) onSample?.invoke(SelfTestSample(
                event.getHistoricalEventTime(index), RawTouchParser.MOVE,
                SelfTestPoint(event.getHistoricalX(index) + offsetX, event.getHistoricalY(index) + offsetY), event.touchFrame(index, absolute = true).pointers,
            ))
        }
        onSample?.invoke(SelfTestSample(event.eventTime, event.action, SelfTestPoint(event.rawX, event.rawY), event.touchFrame(absolute = true).pointers))
        touching = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
        invalidate()
        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
