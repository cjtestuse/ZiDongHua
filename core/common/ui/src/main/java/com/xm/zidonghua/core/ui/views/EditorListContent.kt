package com.xm.zidonghua.core.ui.views

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView

/** Auxiliary tools may scroll; they must never consume the list's entire short viewport. */
class EditorListContent @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val header = (0 until childCount).map { getChildAt(it) }.filterIsInstance<EditorListHeader>().singleOrNull()
        val available = (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom).coerceAtLeast(0)
        val list = (0 until childCount).map { getChildAt(it) }.firstOrNull { it !== header }
        val margins = (list?.layoutParams as? MarginLayoutParams)?.let { it.topMargin + it.bottomMargin } ?: 0
        val density = resources.displayMetrics.density
        // In short windows allow two 48dp command rows and one 72dp item plus spacing.
        // Taller windows retain the usual 120dp list reserve; oversized advice can still scroll.
        val listFloor = minOf((80 * density).toInt() + margins, available / 2)
        val minimumList = minOf((120 * density).toInt() + margins,
            (available - (96 * density).toInt()).coerceAtLeast(listFloor))
        header?.heightLimit = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
            else available - minimumList
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

class EditorListHeader @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : NestedScrollView(context, attrs) {
    internal var heightLimit = Int.MAX_VALUE
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        if (heightLimit == Int.MAX_VALUE) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        val limit = if (mode == MeasureSpec.UNSPECIFIED) heightLimit else minOf(heightLimit, MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
    }
}
