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
package com.xm.zidonghua.feature.smart.config.ui.event

import android.view.View
import androidx.recyclerview.widget.ListAdapter

import com.xm.zidonghua.feature.smart.config.databinding.IncludeFieldEventChildrenBinding


internal fun IncludeFieldEventChildrenBinding.setOnClickListener(listener: (() -> Unit)?) {
    root.setOnClickListener(if (listener == null) null else View.OnClickListener { listener() })
}

internal fun <Item> IncludeFieldEventChildrenBinding.setAdapter(adapter: ListAdapter<Item, *>) {
    list.adapter = adapter
}

internal fun IncludeFieldEventChildrenBinding.setItems(items: List<EventChildrenItem>) {
    list.visibility = View.VISIBLE
    @Suppress("UNCHECKED_CAST")
    (list.adapter as? ListAdapter<EventChildrenItem, *>)?.submitList(items.configurationPreview())
}

/** Keep valid previews short; never conceal a configuration error beyond the preview boundary. */
internal fun List<EventChildrenItem>.configurationPreview(): List<EventChildrenItem> =
    if (drop(3).any { it.isInError }) this else take(3)
