/*
 * Copyright (C) 2026 Kevin Buzeau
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
package com.xm.zidonghua.feature.smart.config.ui.common.bindings.counter

import com.xm.zidonghua.core.ui.validation.validationError

import android.text.InputType
import android.view.View

import com.xm.zidonghua.core.ui.bindings.buttons.MultiStateButtonConfig
import com.xm.zidonghua.core.ui.bindings.buttons.setChecked
import com.xm.zidonghua.core.ui.bindings.buttons.setOnCheckedListener
import com.xm.zidonghua.core.ui.bindings.buttons.setup
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.bindings.dropdown.setSelectedItem
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.utils.NumberInputFilter
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeStaticOrCounterSelectionBinding
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.toNaturalDisplayString
import com.xm.zidonghua.feature.smart.config.ui.common.model.counter.UiOperandType
import com.xm.zidonghua.feature.smart.config.ui.common.model.counter.UiCounterOperatorDropdownItem
import com.xm.zidonghua.feature.smart.config.ui.common.model.counter.UiStaticOrCounterSelection


fun IncludeStaticOrCounterSelectionBinding.setup(
    dropdownItems: List<UiCounterOperatorDropdownItem>,
    onOperatorSelected: (UiCounterOperatorDropdownItem) -> Unit,
    onChangeTypeClicked: (UiOperandType) -> Unit,
    onStaticValueChangedListener: (Double) -> Unit,
    onOpenCounterSelectionClicked: () -> Unit,
    onItemBound: ((UiCounterOperatorDropdownItem, View?) -> Unit)? = null,
) {
    operatorField.setItems(
        label = root.context.getString(R.string.dropdown_comparison_operator_label),
        items = dropdownItems,
        onItemSelected = onOperatorSelected,
        onItemBound = onItemBound,
    )

    valueTypeMultiStateButton.apply {
        setup(
            MultiStateButtonConfig(
                icons = listOf(R.drawable.ic_numbers, R.drawable.ic_change_counter),
                labels = listOf(R.string.config_static_value, R.string.config_counter_value),
                singleSelection = true,
                selectionRequired = true,
            )
        )

        setOnCheckedListener { checkedId ->
            onChangeTypeClicked(
                when (checkedId) {
                    0 -> UiOperandType.STATIC
                    1 -> UiOperandType.COUNTER
                    else -> return@setOnCheckedListener
                }
            )
        }
    }

    staticValueLayout.apply {
        textField.filters = arrayOf(NumberInputFilter(type = Double::class))
        staticValueLayout.textLayout.setHint(R.string.field_counter_operation_value_label)

        setOnTextChangedListener {
            onStaticValueChangedListener(textField.text.toString().toDoubleOrNull() ?: Double.NaN)
        }
    }

    counterValueLayout.setOnClickListener { onOpenCounterSelectionClicked() }
}

fun IncludeStaticOrCounterSelectionBinding.setSelectedOperator(item: UiCounterOperatorDropdownItem) {
    operatorField.setSelectedItem(item)
}

fun IncludeStaticOrCounterSelectionBinding.setValueInfo(uiState: UiStaticOrCounterSelection) {
    when (uiState) {
        is UiStaticOrCounterSelection.CounterValue -> {
            valueTypeMultiStateButton.setChecked(1)

            staticValueLayout.root.visibility = View.GONE
            counterValueLayout.root.visibility = View.VISIBLE

            counterValueLayout.setCounter(uiState)
        }

        is UiStaticOrCounterSelection.StaticValue -> {
            valueTypeMultiStateButton.setChecked(0)

            staticValueLayout.root.visibility = View.VISIBLE
            counterValueLayout.root.visibility = View.GONE

            staticValueLayout.textLayout.validationError = if (uiState.value.isFinite()) null
                else root.context.getString(R.string.config_number_error)
            staticValueLayout.setText(
                if (uiState.value.isFinite()) uiState.value.toNaturalDisplayString() else "",
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED,
            )
        }
    }
}
