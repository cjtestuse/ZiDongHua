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
package com.xm.zidonghua.core.ui.bindings.fields

import com.xm.zidonghua.core.ui.validation.validationError
import android.text.Editable
import android.text.InputType
import android.view.inputmethod.EditorInfo

import androidx.annotation.StringRes

import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputBinding
import com.xm.zidonghua.core.ui.utils.OnAfterTextChangedListener


fun IncludeFieldTextInputBinding.setLabel(@StringRes labelResId: Int) {
    root.setHint(labelResId)
}

fun IncludeFieldTextInputBinding.setText(text: String?, type: Int = InputType.TYPE_CLASS_TEXT) {
    textField.apply {
        val initialized = tag as? Boolean ?: false
        if (initialized && hasFocus()) return

        inputType = type
        imeOptions = (imeOptions and EditorInfo.IME_MASK_ACTION.inv()) or EditorInfo.IME_ACTION_DONE or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setText(text)
        tag = true
    }
}

fun IncludeFieldTextInputBinding.setError(isError: Boolean) {
    setError(R.string.input_field_error_required, isError)
}

fun IncludeFieldTextInputBinding.setError(@StringRes messageId: Int, isError: Boolean) {
    root.validationError = if (isError) root.context.getString(messageId) else null
}

fun IncludeFieldTextInputBinding.setOnTextChangedListener(listener: (Editable) -> Unit) {
    textField.addTextChangedListener(OnAfterTextChangedListener { editable ->
        if (textField.hasFocus()) listener(editable)
    })
}
