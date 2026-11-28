package com.xm.zidonghua.core.ui.typography

import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.xm.zidonghua.core.ui.R
import kotlin.math.roundToInt

/** Update persistent floating menus without restarting their recorder/execution session. */
class InterfaceTextSizeController(private val roots: List<View>) {
    private data class Metrics(val sizeSp: Float, val lineHeightSp: Float)
    private val lists = mutableMapOf<RecyclerView, RecyclerView.OnChildAttachStateChangeListener>()
    private var targetResources: Resources? = null

    fun apply(context: Context) {
        targetResources = context.resources
        roots.forEach(::applyTree)
    }

    private fun applyTree(view: View) {
        val target = targetResources ?: return
        if (view is TextView) {
            val metrics = (view.getTag(R.id.tag_interface_text_metrics) as? Metrics) ?: Metrics(
                pixelsToSp(view.textSize, view.resources),
                pixelsToSp(view.lineHeight.toFloat(), view.resources),
            ).also { view.setTag(R.id.tag_interface_text_metrics, it) }
            val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, metrics.sizeSp, target.displayMetrics)
            if (kotlin.math.abs(view.textSize - size) > 0.1f)
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            val lineHeight = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, metrics.lineHeightSp, target.displayMetrics,
            ).roundToInt()
            if (kotlin.math.abs(view.lineHeight - lineHeight) > 1) TextViewCompat.setLineHeight(view, lineHeight)
        }
        if (view is RecyclerView && view !in lists) {
            val listener = object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) = applyTree(view)
                override fun onChildViewDetachedFromWindow(view: View) = Unit
            }
            lists[view] = listener
            view.addOnChildAttachStateChangeListener(listener)
        }
        if (view is ViewGroup) repeat(view.childCount) { applyTree(view.getChildAt(it)) }
    }

    fun release() {
        lists.forEach { (view, listener) -> view.removeOnChildAttachStateChangeListener(listener) }
        lists.clear()
        targetResources = null
    }

    private fun pixelsToSp(value: Float, resources: Resources): Float =
        if (Build.VERSION.SDK_INT >= 34)
            TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
        else {
            @Suppress("DEPRECATION")
            value / resources.displayMetrics.scaledDensity
        }
}
