package com.xm.zidonghua.core.ui.bindings.dialogs

import androidx.annotation.StringRes
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding

/** Show the edited item, while retaining its screen type for accessibility. */
fun IncludeDialogNavigationTopBarBinding.setContextTitle(@StringRes screenTitle: Int, itemName: String?) {
    val label = root.context.getString(screenTitle)
    val name = itemName?.trim()?.takeIf(String::isNotEmpty)
    dialogTitle.text = name ?: label
    dialogTitle.contentDescription = if (name == null) label else root.context.getString(
        R.string.product_ui_editor_context, label, name,
    )
}
