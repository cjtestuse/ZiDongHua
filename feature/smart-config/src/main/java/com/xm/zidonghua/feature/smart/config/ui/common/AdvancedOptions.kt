package com.xm.zidonghua.feature.smart.config.ui.common

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.RepeatableGesture
import com.xm.zidonghua.core.ui.utils.formatDuration
import com.xm.zidonghua.feature.smart.config.R

/** View state only; folding options never edits the action. */
internal class AdvancedOptionsState(var expanded: Boolean = false)
internal class AdvancedOptions(
    private val button: MaterialButton,
    private val summary: TextView,
    private val content: View,
    private val state: AdvancedOptionsState,
) {
    init { content.setTag(com.xm.zidonghua.core.ui.R.id.configuration_reveal, { expand() }); button.setOnClickListener { state.expanded = !state.expanded; update() }; update() }
    fun render(description: String, invalid: Boolean = false) {
        summary.text = description
        if (invalid) state.expanded = true
        update()
    }
    fun expand() { state.expanded = true; update() }
    private fun update() {
        content.isVisible = state.expanded
        summary.isVisible = !state.expanded && summary.text.isNotBlank()
        button.setIconResource(if (state.expanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
        androidx.core.view.ViewCompat.setStateDescription(button, button.context.getString(
            if (state.expanded) R.string.product_ui_collapse else R.string.product_ui_expand))
    }
}

internal fun RepeatableGesture.optionsSummary(context: Context): String = buildList {
    add(context.getString(R.string.productivity_repeat_count, if (isRepeatInfinite) "∞" else repeatCount.toString()))
    if (repeatDelayMs != 0L) add(context.getString(R.string.productivity_after_each, formatDuration(repeatDelayMs)))
    (this@optionsSummary as? Click)?.takeIf { it.positionType == Click.PositionType.ON_DETECTED_CONDITION }
        ?.clickOffset?.takeIf { it.x != 0 || it.y != 0 }?.let {
            add(context.getString(R.string.productivity_coordinate_offset, it.x, it.y))
        }
}.joinToString(" · ")
