package com.xm.zidonghua.core.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.text.TextUtils
import android.text.TextPaint
import androidx.appcompat.widget.AppCompatImageButton
import com.google.android.material.color.MaterialColors
import com.xm.zidonghua.core.ui.R

/** Visible menu names without increasing the window size or changing input routing. */
class LabeledMenuButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatImageButton(context, attrs) {
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var label: String
    init {
        val values = context.obtainStyledAttributes(attrs, R.styleable.LabeledMenuButton)
        label = values.getString(R.styleable.LabeledMenuButton_menuActionLabel).orEmpty()
        values.recycle()
    }
    fun setMenuLabel(text: CharSequence) { if(label != text.toString()) { label = text.toString(); invalidate() } }
    override fun onDraw(canvas: Canvas) {
        if (label.isEmpty()) { super.onDraw(canvas); return }
        val density = resources.displayMetrics.density
        canvas.save(); canvas.translate(0f, -6f * density); super.onDraw(canvas); canvas.restore()
        labelPaint.textSize = 10f * density * resources.configuration.fontScale.coerceIn(1f,1.2f)
        labelPaint.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
        labelPaint.alpha = if(isEnabled) 255 else 98
        val text = TextUtils.ellipsize(label, labelPaint, (width - 4f * density).coerceAtLeast(1f), TextUtils.TruncateAt.END)
        canvas.drawText(text.toString(), width / 2f, height - 3f * density - labelPaint.fontMetrics.descent, labelPaint)
    }
}
