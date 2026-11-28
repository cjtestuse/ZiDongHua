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
package com.xm.zidonghua.feature.smart.config.ui.counter.creation

import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonVisibility
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogCounterCreationBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.launch

import kotlin.getValue
import com.xm.zidonghua.core.ui.utils.NumberInputFilter

class CounterCreationDialog(
    private val onCounterCreated: ((String) -> Unit)? = null,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** View model for this dialog. */
    private val viewModel: CountersCreationViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { counterCreationViewModel() },
    )

    private lateinit var viewBinding: DialogCounterCreationBinding

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogCounterCreationBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                dialogTitle.setText(R.string.dialog_title_new_counter)

                setButtonVisibility(DialogNavigationButton.DELETE, View.GONE)
                setButtonVisibility(DialogNavigationButton.SAVE, View.VISIBLE)
                setButtonVisibility(DialogNavigationButton.DISMISS, View.VISIBLE)
                buttonDismiss.setDebouncedOnClickListener { back() }
                buttonSave.setDebouncedOnClickListener {
                    val name = viewModel.createCounter() ?: return@setDebouncedOnClickListener
                    backAndThen { onCounterCreated?.invoke(name) }
                }
            }

            fieldName.root.hint = context.getString(R.string.generic_name)
            fieldName.textField.doAfterTextChanged { viewModel.setName(it.toString()) }

            fieldStartingValue.root.hint = context.getString(R.string.field_new_counter_starting_value)
            fieldStartingValue.textField.filters = arrayOf(NumberInputFilter(Double::class))
            fieldStartingValue.textField.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            fieldStartingValue.textField.setText("0")
            fieldStartingValue.textField.doAfterTextChanged {
                viewModel.setStartingValue(it.toString().toDoubleOrNull() ?: Double.NaN)
            }
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.layoutTopBar.setDraftCompletion()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::updateUi) }
            }
        }
    }

    private fun updateUi(uiState: CounterCreationUiState?) {
        uiState ?: return

        viewBinding.apply {
            fieldStartingValue.setError(R.string.config_number_error, uiState.valueError)
            layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, uiState.canBeSaved)
            fieldName.setError(
                messageId = R.string.field_counter_name_already_declared,
                isError = uiState.nameError,
            )
        }
    }
}
