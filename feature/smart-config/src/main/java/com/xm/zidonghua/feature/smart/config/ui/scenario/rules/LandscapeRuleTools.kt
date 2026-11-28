package com.xm.zidonghua.feature.smart.config.ui.scenario.rules

import android.view.View
import android.view.ViewGroup
import androidx.constraintlayout.widget.ConstraintLayout
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.ContentRuleListBinding

/** Keep existing batch bindings/callbacks; Flow wraps the combined tools when text needs more room. */
internal fun ContentRuleListBinding.compactLandscapeTools() {
    val tools = root.findViewById<ConstraintLayout>(R.id.landscape_rule_tools) ?: return
    val normal = batchEditor.batchNormal
    if (normal.parent !== tools) {
        (normal.parent as ViewGroup).removeView(normal)
        tools.addView(normal, ConstraintLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    batchEditor.batchSpacer.visibility = View.GONE
    batchEditor.batchUndo.text = ""
    batchEditor.batchUndo.minimumWidth = 0
    batchEditor.batchUndo.minWidth = 0
    batchEditor.batchUndo.layoutParams = batchEditor.batchUndo.layoutParams.apply {
        width = root.resources.getDimensionPixelSize(com.xm.zidonghua.core.ui.R.dimen.touch_target_min)
    }
}

internal fun ContentRuleListBinding.setLandscapeSelection(active: Boolean) {
    root.findViewById<View>(R.id.landscape_rule_tools)?.visibility = if (active) View.GONE else View.VISIBLE
}
