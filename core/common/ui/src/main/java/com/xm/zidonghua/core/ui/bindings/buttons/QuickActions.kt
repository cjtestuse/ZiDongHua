package com.xm.zidonghua.core.ui.bindings.buttons

import android.view.View
import androidx.annotation.StringRes
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.isVisible
import com.xm.zidonghua.core.ui.databinding.IncludeFloatingActionButtonsBinding

data class QuickAction(@param:StringRes val label: Int, val enabled: Boolean = true, val onClick: () -> Unit)

/** Two direct creation shortcuts. Copy, clear and save use the page header. */
fun IncludeFloatingActionButtonsBinding.setActions(create: QuickAction, record: QuickAction? = null) {
    fun View.bind(action: QuickAction?) {
        isVisible = action != null
        isEnabled = action?.enabled == true
        if (action == null) { setOnClickListener(null); return }
        contentDescription = context.getString(action.label)
        TooltipCompat.setTooltipText(this, contentDescription)
        setOnClickListener { if (isEnabled && root.isEnabled) action.onClick() }
    }
    primary.bind(create)
    buttonRecord.bind(record)
}
