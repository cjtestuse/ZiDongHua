package com.xm.zidonghua.feature.smart.config.ui.common

import com.xm.zidonghua.core.ui.validation.validationError

import android.content.Context
import android.text.InputType
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.textfield.*
import com.xm.zidonghua.core.ui.bindings.dropdown.*
import com.xm.zidonghua.feature.smart.config.R

/** Raw digits and unit are retained while a form is rebuilt or a nested editor is open. */
internal data class DurationFieldState(var text: String, var unit: TimeUnitDropDownItem) {
    constructor(milliseconds: Long) : this(milliseconds.findAppropriateTimeUnit().formatDuration(milliseconds), milliseconds.findAppropriateTimeUnit())
    fun value(): Long = text.parseDurationMs(unit)
}
internal fun durationField(context: Context, title: Int, state: DurationFieldState, range: LongRange,
    changed: (Long) -> Unit, focus: (android.widget.EditText) -> Unit): LinearLayout {
    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    val valueLayout = TextInputLayout(context).apply { hint = context.getString(title) }
    val value = TextInputEditText(valueLayout.context).apply {
        isSingleLine = true; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        filters = arrayOf(com.xm.zidonghua.core.ui.utils.NumberInputFilter(Double::class)); setText(state.text)
    }
    valueLayout.addView(value)
    val unitLayout = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle)
        .apply { hint = context.getString(com.xm.zidonghua.core.ui.R.string.dropdown_label_time_unit) }
    val unit = MaterialAutoCompleteTextView(unitLayout.context).apply {
        inputType = InputType.TYPE_NULL
        setText(context.getString(state.unit.title), false)
    }
    unitLayout.addView(unit)
    fun bound(ms: Long): String {
        val unit = ms.findAppropriateTimeUnit()
        return unit.formatDuration(ms) + " " + context.getString(unit.title)
    }
    fun validate() {
        val ms = state.value()
        valueLayout.validationError = if (ms in range) null else context.getString(R.string.config_duration_range,
            bound(range.first), bound(range.last))
        changed(if (ms in range) ms else -1)
    }
    value.doAfterTextChanged { state.text = it?.toString().orEmpty(); validate() }
    unit.setItems(timeUnitDropdownItems, { state.unit = it; value.clearFocus(); validate() })
    val gap = (8 * context.resources.displayMetrics.density).toInt()
    row.addView(valueLayout, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = gap })
    row.addView(unitLayout, LinearLayout.LayoutParams((112 * context.resources.displayMetrics.density).toInt(), -2))
    focus(value)
    // Render the error without modifying the enclosing draft during form construction.
    valueLayout.validationError = if (state.value() !in range) context.getString(R.string.config_duration_range,
        bound(range.first), bound(range.last)) else null
    return row
}
