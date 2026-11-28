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
package com.xm.zidonghua.feature.smart.config.ui.condition.screen.number

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.setupConditionTest
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import android.text.InputFilter
import android.util.Log
import com.xm.zidonghua.feature.smart.config.ui.common.starters.withScreenCapture
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xm.zidonghua.feature.help.getTipsNavigator

import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.feature.help.Tip
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.fields.setDescription
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setOnValueChangedFromUserListener
import com.xm.zidonghua.core.ui.bindings.fields.setSliderRange
import com.xm.zidonghua.core.ui.bindings.fields.setSliderValue
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.core.ui.bindings.fields.setValueLabelState
import com.xm.zidonghua.core.ui.bindings.fields.setHelperText
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigConditionNumberBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.counter.setSelectedOperator
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.counter.setValueInfo
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.counter.setup
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.bindings.dropdown.setSelectedItem
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConditionsWithAssociatedActionsDialog
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.allNumberFormatDropdownItems
import com.xm.zidonghua.feature.smart.config.ui.common.model.counter.allCounterComparisonOperatorDropdownItems
import com.xm.zidonghua.feature.smart.config.ui.condition.OnConditionConfigCompleteListener
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.areaselector.ConditionAreaSelectorMenu
import com.xm.zidonghua.feature.smart.config.ui.counter.selection.CounterSelectionDialog

import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.launch
import kotlin.getValue
import kotlin.math.roundToInt

class NumberConditionDialog(
    private val listener: OnConditionConfigCompleteListener,
    private val purpose: com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose = com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose.START,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** The view model for this dialog. */
    private val viewModel: NumberConditionViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { numberConditionViewModel() },
    )

    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogConfigConditionNumberBinding

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogConfigConditionNumberBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                dialogTitle.text = purpose.editorTitle(context, R.string.item_number_condition_title)

                buttonDismiss.setDebouncedOnClickListener { back() }
                buttonSave.apply {
                    visibility = View.VISIBLE
                    setDebouncedOnClickListener {
                        listener.onConfirmClicked()
                        super.back()
                    }
                }
                buttonDelete.apply {
                    visibility = View.VISIBLE
                    setDebouncedOnClickListener { onDeleteClicked() }
                }
            }

            fieldEditName.apply {
                setLabel(R.string.generic_name)
                setOnTextChangedListener { viewModel.setName(it.toString()) }
                textField.filters = arrayOf<InputFilter>(
                    InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length))
                )
            }
            hideSoftInputOnFocusLoss(fieldEditName.textField)

            editValueLayout.apply {
                setup(
                    dropdownItems = allCounterComparisonOperatorDropdownItems(),
                    onOperatorSelected = viewModel::setComparisonOperator,
                    onChangeTypeClicked = viewModel::setOperandType,
                    onStaticValueChangedListener = { newValue ->
                        viewModel.setOperationValue(CounterOperationValue.Number(newValue))
                    },
                    onOpenCounterSelectionClicked = {
                        showCounterSelectionDialog { counterSelected ->
                            viewModel.setOperationValue(CounterOperationValue.Counter(counterSelected))
                        }
                    },
                    onItemBound = { item, view ->
                    }
                )
                hideSoftInputOnFocusLoss(staticValueLayout.textField)
            }

            fieldNumberFormat.setItems(
                label = context.getString(R.string.field_number_condition_number_format_label),
                items = allNumberFormatDropdownItems(),
                onItemSelected = viewModel::setNumberFormat,
            )

            fieldSelectArea.apply {
                setTitle(context.getString(R.string.generic_detection_area_title))
                setOnClickListener { showDetectionAreaSelector() }
            }

            fieldSliderThreshold.apply {
                setHelperText(context.getString(R.string.config_number_threshold_hint))
                setTitle(context.getString(R.string.config_number_threshold_title))
                setValueLabelState(isEnabled = true, prefix = "%")
                setSliderRange(0f, 100f)
                setOnValueChangedFromUserListener { value -> viewModel.setThreshold(value.roundToInt()) }
            }
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.layoutTopBar.setDraftCompletion()
        setupConditionTest(viewBinding.layoutTopBar)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch { viewModel.isEditingCondition.collect(::onConditionEditingStateChanged) }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::updateUi) }
            }
        }
    }

    override fun back() {
        if (viewModel.hasUnsavedModifications()) {
            context.showCloseWithoutSavingDialog {
                listener.onDismissClicked()
                super.back()
            }
            return
        }

        listener.onDismissClicked()
        super.back()
    }

    private fun updateUi(uiState: NumberConditionUiState?) {
        if (uiState == null) return

        viewBinding.apply {
            layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, uiState.canBeSaved)
            fieldEditName.setText(uiState.name)
            fieldEditName.setError(uiState.nameError)

            editValueLayout.setSelectedOperator(uiState.selectorOperatorDropdownItem)
            editValueLayout.setValueInfo(uiState.operandValue)
            effectDesc.text = uiState.conditionEffectDesc

            fieldNumberFormat.setSelectedItem(uiState.numberFormatDropdownItem)
            fieldSelectArea.setDescription(uiState.detectionAreaDescription)
            fieldSelectArea.setError(uiState.detectionAreaError)
            fieldSliderThreshold.setSliderValue(uiState.detectionThreshold.toFloat())
        }
    }

    private fun onDeleteClicked() {
        if (viewModel.isConditionRelatedToClick()) {
            context.showDeleteConditionsWithAssociatedActionsDialog { onConfirmDelete() }
            return
        }

        context.showDeleteConfirmationDialog { onConfirmDelete() }
    }

    private fun onConfirmDelete() {
        listener.onDeleteClicked()
        super.back()
    }

    private fun onConditionEditingStateChanged(isEditing: Boolean) {
        if (!isEditing) {
            Log.e(TAG, "Closing ConditionDialog because there is no condition edited")
            finish()
        }
    }

    private fun showCounterSelectionDialog(onCounterSelected: (String) -> Unit) {
        overlayManager.navigateTo(
            context = context,
            newOverlay = CounterSelectionDialog(onCounterSelected),
            hideCurrent = true,
        )
    }

    private fun showDetectionAreaSelector() = withScreenCapture {
        overlayManager.navigateTo(
            context = context,
            newOverlay = ConditionAreaSelectorMenu(
                onHelpClicked = { context.getTipsNavigator().showTipDialog(context, Tip.NUMBER_DETECTION_AREA) },
                onAreaSelected = viewModel::setDetectionArea,
            ),
            hideCurrent = true,
        )
    }
}

private const val TAG = "NumberConditionDialog"
