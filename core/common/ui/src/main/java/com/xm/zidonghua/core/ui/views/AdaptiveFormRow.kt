package com.xm.zidonghua.core.ui.views

import android.content.Context
import android.content.res.Configuration
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.xm.zidonghua.core.ui.R

/** Only short fields share a row; narrow windows and enlarged text retain a readable column. */
class AdaptiveFormRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    var forceVertical = false
        set(value) { if (field != value) { field = value; requestLayout() } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val visible = (0 until childCount).map(::getChildAt).filter { it.visibility != View.GONE }
        val gap = resources.getDimensionPixelSize(R.dimen.configuration_form_spacing)
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val minimum = (160 * resources.displayMetrics.density).toInt() * visible.size + gap * (visible.size - 1).coerceAtLeast(0)
        val horizontal = !forceVertical && visible.size > 1 &&
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.fontScale <= 1.3f && available >= minimum
        orientation = if (horizontal) HORIZONTAL else VERTICAL
        gravity = Gravity.TOP
        visible.forEachIndexed { index, child ->
            val params = child.layoutParams as LayoutParams
            params.width = if (horizontal) 0 else LayoutParams.MATCH_PARENT
            params.weight = if (horizontal) 1f else 0f
            params.marginEnd = if (horizontal && index < visible.lastIndex) gap else 0
            params.bottomMargin = if (!horizontal && index < visible.lastIndex) gap else 0
            params.resolveLayoutDirection(layoutDirection)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
