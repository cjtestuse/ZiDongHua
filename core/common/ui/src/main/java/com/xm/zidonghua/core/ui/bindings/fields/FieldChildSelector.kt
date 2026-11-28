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

import com.xm.zidonghua.core.ui.validation.setConfigurationIssue
import com.xm.zidonghua.core.ui.validation.setRequirementLabel
import com.xm.zidonghua.core.ui.validation.configurationFieldLabel
import android.view.View
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as MaterialR
import androidx.appcompat.R as AppCompatR
import com.xm.zidonghua.core.base.extensions.setLeftCompoundDrawable
import com.xm.zidonghua.core.ui.R

import com.xm.zidonghua.core.ui.bindings.ALPHA_DISABLED
import com.xm.zidonghua.core.ui.bindings.ALPHA_ENABLED
import com.xm.zidonghua.core.ui.bindings.other.setIcons
import com.xm.zidonghua.core.ui.bindings.other.setTexts
import com.xm.zidonghua.core.ui.bindings.setTextOrGone
import com.xm.zidonghua.core.ui.databinding.IncludeFieldChildSelectorBinding


fun IncludeFieldChildSelectorBinding.setTitle(titleText: String) {
    title.setTextOrGone(titleText)
}

fun IncludeFieldChildSelectorBinding.setChildrenIcons(childrenIcons: List<Int>) {
    childrenContainer.setIcons(childrenIcons)
}

fun IncludeFieldChildSelectorBinding.setChildrenTexts(childrenTexts: List<String>) {
    childrenContainer.apply {
        root.visibility = View.VISIBLE
        setTexts(childrenTexts)
    }
    description.setTextOrGone(null)
}

fun IncludeFieldChildSelectorBinding.setDescription(text: String?) {
    childrenContainer.root.visibility = View.INVISIBLE
    description.setTextOrGone(text)
}

fun IncludeFieldChildSelectorBinding.setEnabled(isEnabled: Boolean) {
    root.isEnabled = isEnabled
    root.alpha = if (isEnabled) ALPHA_ENABLED else ALPHA_DISABLED
}

fun IncludeFieldChildSelectorBinding.setOnClickListener(listener: () -> Unit) {
    root.setOnClickListener { listener() }
}


fun IncludeFieldChildSelectorBinding.setError(inError: Boolean) = setError(inError, required = true)

fun IncludeFieldChildSelectorBinding.setError(inError: Boolean, required: Boolean) {
    val label = title.configurationFieldLabel(title.text)
    title.setRequirementLabel(label, required && inError)
    root.setConfigurationIssue(label, inError) { show ->
    title.setLeftCompoundDrawable(if (show) R.drawable.ic_badge_error else null)
    title.setTextColor(MaterialColors.getColor(root, if (show) AppCompatR.attr.colorError else MaterialR.attr.colorOnSurface))
    description.setTextColor(MaterialColors.getColor(root, if (show) AppCompatR.attr.colorError else MaterialR.attr.colorOnSurfaceVariant))
    }
}
