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
package com.xm.zidonghua.core.ui.bindings.dropdown

import android.view.View
import com.xm.zidonghua.core.ui.databinding.IncludeInputFieldDropdownBinding
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.textfield.MaterialAutoCompleteTextView


fun <T: DropdownItem> IncludeInputFieldDropdownBinding.setItems(
    items: List<T>,
    onItemSelected: (T) -> Unit,
    label: String? = null,
    onItemBound: ((T, View?) -> Unit)? = null,
) {
    textLayout.apply {
        endIconMode = TextInputLayout.END_ICON_DROPDOWN_MENU
        isHintEnabled = label != null
        hint = label
    }

    textField.setItems(items, onItemSelected, onItemBound)
}

/** Non-editable selectors must retain all choices when AutoComplete runs its asynchronous filter. */
fun <T: DropdownItem> MaterialAutoCompleteTextView.setItems(
    items: List<T>,
    onItemSelected: (T) -> Unit,
    onItemBound: ((T, View?) -> Unit)? = null,
) {
    val dropdownViewMonitor = DropdownViewsMonitor()
    fun select(item: T) {
        dismissDropDown()
        setText(resources.getString(item.title), false)
        onItemSelected(item)
    }

    onItemBound?.let { onBoundListener ->
        setOnDismissListener {
            items.forEach { item -> onBoundListener(item, null) }
            dropdownViewMonitor.clearBoundViews()
        }
    }

    setAdapter(
        DropdownAdapter(
            items = items,
            onItemSelected = ::select,
            onItemViewStateChanged = { item, view, isBound ->
                when {
                    isBound && dropdownViewMonitor.onViewBound(item, view) -> onItemBound?.invoke(item, view)
                    !isBound && dropdownViewMonitor.onViewUnbound(item, view) -> onItemBound?.invoke(item, null)
                }
            },
        )
    )
    // Keyboard and accessibility selection must behave like touching the item view.
    setOnItemClickListener { _, _, position, _ -> items.getOrNull(position)?.let(::select) }
}

fun IncludeInputFieldDropdownBinding.setSelectedItem(item: DropdownItem) {
    textField.setText(textField.resources.getString(item.title), false)

    textLayout.apply {
        if (item.helperText != null) {
            isHelperTextEnabled = true
            helperText = resources.getString(item.helperText)
        } else {
            isHelperTextEnabled = false
        }

        if (item.icon != null) setStartIconDrawable(item.icon)
    }
}
