package com.xm.zidonghua.core.ui.bindings.fields

import com.xm.zidonghua.core.ui.validation.validationError
import com.xm.zidonghua.core.ui.validation.setRequiredField

import androidx.annotation.StringRes
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputWithCheckboxBinding
import com.xm.zidonghua.core.ui.utils.NumberInputFilter
import com.xm.zidonghua.core.ui.R

fun IncludeFieldTextInputWithCheckboxBinding.setupExecutionCount(
    @StringRes label: Int, onCount: (Int) -> Unit, onInfinite: () -> Unit,
) {
    setup(label, R.drawable.ic_infinite, disableInputWithCheckbox = true)
    buttonCheckbox.contentDescription = root.context.getString(R.string.execution_unlimited)
    buttonCheckbox.text = root.context.getString(R.string.config_no_limit)
    buttonCheckbox.icon = null
    textField.filters = arrayOf(NumberInputFilter(Int::class))
    setOnTextChangedListener { onCount(it.toString().toIntOrNull() ?: 0) }
    setOnCheckboxClickedListener(onInfinite)
}

fun IncludeFieldTextInputWithCheckboxBinding.updateExecutionCount(count: Int, infinite: Boolean, max: Int = 99999) {
    setNumericValue(count.takeIf { it > 0 }?.toString().orEmpty(), force = infinite)
    setChecked(infinite)
    editTextFieldLayout.setRequiredField(!infinite)
    editTextFieldLayout.validationError = if (!infinite && count !in 1..max)
        root.context.getString(R.string.config_number_range, 1L, max.toLong()) else null
}
