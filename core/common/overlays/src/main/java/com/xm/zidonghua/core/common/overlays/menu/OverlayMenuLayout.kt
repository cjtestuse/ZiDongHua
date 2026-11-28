package com.xm.zidonghua.core.common.overlays.menu

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.RequiresApi

/** Keep cached controls and geometry while their window is transparent. */
class OverlayMenuLayout @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {
    var isContentDrawingPaused = false
        private set

    fun pauseContentDrawing(paused: Boolean) {
        if (isContentDrawingPaused == paused) return
        isContentDrawingPaused = paused
        if (!paused) invalidate()
    }

    @RequiresApi(26)
    override fun onDescendantInvalidated(child: View, target: View) {
        if (!isContentDrawingPaused) super.onDescendantInvalidated(child, target)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (!isContentDrawingPaused) super.dispatchDraw(canvas)
    }
}
