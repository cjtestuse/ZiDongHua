package com.xm.zidonghua.core.ui.bindings

import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.databinding.OverlayStepDebugPanelBinding

/** Shared step-debug viewport sizing. Long content remains scrollable. */
fun OverlayStepDebugPanelBinding.fitToViewport(safeWidth: Int, safeHeight: Int, menuWidth: Int) {
    root.layoutParams = (root.layoutParams ?: ViewGroup.LayoutParams(0, 0)).apply {
        width = minOf(root.resources.getDimensionPixelSize(R.dimen.overlay_step_debug_panel_width),
            (safeWidth - menuWidth).coerceAtLeast(1))
        height = ViewGroup.LayoutParams.WRAP_CONTENT
    }
    root.measure(View.MeasureSpec.makeMeasureSpec(root.layoutParams.width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(safeHeight.coerceAtLeast(1), View.MeasureSpec.AT_MOST))
    root.layoutParams = root.layoutParams.apply { height = root.measuredHeight }
}

/** Hidden toolbar items must not shrink the panel after switching execution modes. */
fun ViewGroup.stepDebugMenuWidth(landscape: Boolean): Int {
    val count = if (landscape) children.count { it.visibility != View.GONE } else 1
    return resources.getDimensionPixelSize(R.dimen.overlay_menu_btn_size) * count + paddingLeft + paddingRight
}
