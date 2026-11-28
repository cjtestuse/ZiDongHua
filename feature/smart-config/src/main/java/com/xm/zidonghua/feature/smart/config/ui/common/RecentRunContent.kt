package com.xm.zidonghua.feature.smart.config.ui.common

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.LinearLayout
import com.xm.zidonghua.feature.smart.config.R

/** Reserve the entire (possibly stacked) action bar before allocating the scroll viewport. */
internal class RecentRunContent @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val scroll = findViewById<android.view.View>(R.id.recent_run_scroll)
        val actions = findViewById<android.view.View>(R.id.recent_run_actions)
        fun childWidth(child: android.view.View) = ViewGroup.getChildMeasureSpec(
            widthMeasureSpec, paddingLeft + paddingRight, child.layoutParams.width)
        actions.measure(childWidth(actions), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val remaining = (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom - actions.measuredHeight)
            .coerceAtLeast(0)
        scroll.measure(childWidth(scroll), MeasureSpec.makeMeasureSpec(remaining, mode))
        setMeasuredDimension(
            resolveSize(maxOf(actions.measuredWidth, scroll.measuredWidth) + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(actions.measuredHeight + scroll.measuredHeight + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }
}
