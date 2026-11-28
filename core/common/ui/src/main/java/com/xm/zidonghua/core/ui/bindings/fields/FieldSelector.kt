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
package com.xm.zidonghua.core.ui.bindings.fields

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.View

import com.xm.zidonghua.core.ui.bindings.ALPHA_DISABLED
import com.xm.zidonghua.core.ui.bindings.ALPHA_ENABLED
import com.xm.zidonghua.core.ui.validation.setConfigurationIssue
import com.xm.zidonghua.core.ui.validation.setRequirementLabel
import com.xm.zidonghua.core.ui.validation.configurationFieldLabel
import com.xm.zidonghua.core.ui.bindings.other.setDescription
import com.xm.zidonghua.core.ui.bindings.other.setError
import com.xm.zidonghua.core.ui.bindings.other.setTitle
import com.xm.zidonghua.core.ui.bindings.other.setupDescriptions
import com.xm.zidonghua.core.ui.databinding.IncludeFieldSelectorBinding


fun IncludeFieldSelectorBinding.setTitle(titleText: String) {
    titleAndDescription.setTitle(titleText)
}

fun IncludeFieldSelectorBinding.setupDescriptions(descriptions: List<String>) {
    titleAndDescription.setupDescriptions(descriptions)
}

fun IncludeFieldSelectorBinding.setDescription(descriptionIndex: Int) {
    titleAndDescription.setDescription(descriptionIndex)
}

fun IncludeFieldSelectorBinding.setDescription(description: String?) {
    titleAndDescription.setDescription(description)
}

fun IncludeFieldSelectorBinding.setError(inError: Boolean) = setError(inError, required = true)

fun IncludeFieldSelectorBinding.setError(inError: Boolean, required: Boolean) {
    val title = titleAndDescription.title
    val label = title.configurationFieldLabel(title.text)
    title.setRequirementLabel(label, required && inError)
    root.setConfigurationIssue(label, inError) { titleAndDescription.setError(it) }
}

fun IncludeFieldSelectorBinding.setIconBitmap(bitmap: Bitmap?) {
    icon.visibility = if (bitmap == null) View.GONE else View.VISIBLE
    icon.setImageBitmap(bitmap)
}

fun IncludeFieldSelectorBinding.setImageDrawable(drawable: Drawable?) {
    icon.visibility = if (drawable == null) View.GONE else View.VISIBLE
    icon.setImageDrawable(drawable)
}

fun IncludeFieldSelectorBinding.setEnabled(isEnabled: Boolean) {
    root.isEnabled = isEnabled
    root.alpha = if (isEnabled) ALPHA_ENABLED else ALPHA_DISABLED
}

fun IncludeFieldSelectorBinding.setOnClickListener(listener: (() -> Unit)?) {
    if (listener == null) root.setOnClickListener(null)
    else root.setOnClickListener { listener() }
}
