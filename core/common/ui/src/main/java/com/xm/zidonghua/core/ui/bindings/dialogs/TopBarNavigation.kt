/*
 * Copyright (C) 2023 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.core.ui.bindings.dialogs

import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import com.xm.zidonghua.core.ui.R
import androidx.annotation.StringRes
import androidx.appcompat.widget.TooltipCompat
import com.google.android.material.button.MaterialButton

/** Save and draft completion share one visual control; their accessible label retains the scope. */
fun MaterialButton.setActionLabel(@StringRes label: Int) {
    setActionLabel(context.getString(label))
}

fun MaterialButton.setActionLabel(label: CharSequence) {
    text = label
    contentDescription = label
    TooltipCompat.setTooltipText(this, contentDescription)
}

/** Returning from a list or chooser keeps the parent editor and its draft. */
fun IncludeDialogNavigationTopBarBinding.setBackNavigation() {
    buttonDismiss.setIconResource(R.drawable.ic_back)
    buttonDismiss.contentDescription = root.context.getString(R.string.product_ui_back)
}

fun IncludeDialogNavigationTopBarBinding.setButtonEnabledState(buttonType: DialogNavigationButton, enabled: Boolean) {
    when (buttonType) {
        DialogNavigationButton.SAVE -> buttonSave.isEnabled = enabled
        DialogNavigationButton.DISMISS -> buttonDismiss.isEnabled = enabled
        DialogNavigationButton.DELETE -> buttonDelete.isEnabled = enabled
    }
    TooltipCompat.setTooltipText(buttonDelete, buttonDelete.contentDescription)
    (root.getTag(com.xm.zidonghua.core.ui.R.id.configuration_completion_refresh) as? (() -> Unit))?.invoke()
}

fun IncludeDialogNavigationTopBarBinding.setButtonVisibility(buttonType: DialogNavigationButton, visibility: Int) {
    when (buttonType) {
        DialogNavigationButton.SAVE -> buttonSave.visibility = visibility
        DialogNavigationButton.DISMISS -> buttonDismiss.visibility = visibility
        DialogNavigationButton.DELETE -> buttonDelete.visibility = visibility
    }
    listOf(buttonDismiss, buttonDelete, buttonSave).forEach {
        TooltipCompat.setTooltipText(it, it.contentDescription)
    }
}

enum class DialogNavigationButton {
    DISMISS,
    DELETE,
    SAVE,
}
