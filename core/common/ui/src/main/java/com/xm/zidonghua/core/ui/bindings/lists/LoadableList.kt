/*
 * Copyright (C) 2024 Kevin Buzeau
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
package com.xm.zidonghua.core.ui.bindings.lists

import androidx.recyclerview.widget.RecyclerView
import com.xm.zidonghua.core.ui.R
import android.view.View
import android.content.res.Configuration
import androidx.annotation.StringRes
import com.xm.zidonghua.core.ui.databinding.IncludeLoadableListBinding

fun IncludeLoadableListBinding.setEmptyText(@StringRes id: Int, @StringRes secondaryId: Int? = null) {
    emptyText.setText(id)

    if (secondaryId == null) {
        emptySecondary.visibility = View.GONE
    } else {
        emptySecondary.visibility = View.VISIBLE
        emptySecondaryText.setText(secondaryId)
    }
}

fun IncludeLoadableListBinding.updateState(items: Collection<Any>?) {
    when {
        items == null -> {
            loading.visibility = View.VISIBLE
            list.visibility = View.GONE
            empty.visibility = View.GONE
        }
        items.isEmpty() -> {
            loading.visibility = View.GONE
            list.visibility = View.GONE
            empty.visibility = View.VISIBLE
        }
        else -> {
            loading.visibility = View.GONE
            list.visibility = View.VISIBLE
            empty.visibility = View.GONE
        }
    }
}

/** Allows the last row to scroll above every visible shortcut in the vertical stack. */
fun RecyclerView.reserveFloatingActionsSpace(actions: android.view.ViewGroup? = null, inlineActions: Boolean = false) {
    if (inlineActions && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        // Landscape list editors allocate a real footer for creation controls.
        // No floating button is covering the rows, so a 144dp bottom inset would hide them.
        setPadding(paddingLeft, paddingTop, paddingRight, (16 * resources.displayMetrics.density).toInt())
        clipToPadding = false
        return
    }
    actions?.measure(View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED),
        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
    val count = actions?.let { group -> (0 until group.childCount).count { group.getChildAt(it).visibility != View.GONE } } ?: 1
    val step = resources.getDimensionPixelSize(R.dimen.quick_action_size) +
        resources.getDimensionPixelSize(R.dimen.quick_action_spacing)
    val space = resources.getDimensionPixelSize(R.dimen.list_single_fab_bottom_padding) + (count - 1).coerceAtLeast(0) * step
    setPadding(paddingLeft, paddingTop, paddingRight, maxOf(paddingBottom, space, actions?.measuredHeight ?: 0))
    clipToPadding = false
    // In landscape the shortcut stack occupies much of the available height.
    // Keep empty-state guidance beside it instead of underneath the buttons.
    (parent as? View)?.findViewById<View>(R.id.empty)?.let { empty ->
        val margin = resources.getDimensionPixelSize(R.dimen.space_6)
        val sideInset = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            maxOf(resources.getDimensionPixelSize(R.dimen.list_single_fab_bottom_padding),actions?.measuredWidth ?: 0) else 0
        empty.setPaddingRelative(margin, empty.paddingTop, margin + sideInset, empty.paddingBottom)
    }
}
