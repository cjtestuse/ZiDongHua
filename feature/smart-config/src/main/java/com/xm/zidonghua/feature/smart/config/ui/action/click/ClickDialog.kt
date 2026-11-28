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
package com.xm.zidonghua.feature.smart.config.ui.action.click

import com.xm.zidonghua.core.ui.validation.validationError

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import com.xm.zidonghua.feature.smart.config.ui.common.AdvancedOptions
import com.xm.zidonghua.feature.smart.config.ui.common.AdvancedOptionsState
import com.xm.zidonghua.feature.smart.config.ui.common.optionsSummary

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import com.xm.zidonghua.core.ui.bindings.fields.setupExecutionCount
import com.xm.zidonghua.core.ui.bindings.fields.updateExecutionCount
import android.text.InputFilter
import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.core.graphics.toPoint
import androidx.core.graphics.toPointF
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.common.actions.GESTURE_DURATION_MAX_VALUE
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.common.overlays.dialog.implementation.ClickModeDialog
import com.xm.zidonghua.core.common.overlays.menu.implementation.PositionSelectorMenu
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.ui.bindings.buttons.MultiStateButtonConfig
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setSupportingText
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setButtonConfig
import com.xm.zidonghua.core.ui.bindings.fields.setChecked
import com.xm.zidonghua.core.ui.bindings.fields.setDescription
import com.xm.zidonghua.core.ui.bindings.fields.setEnabled
import com.xm.zidonghua.core.ui.bindings.fields.setIconBitmap
import com.xm.zidonghua.core.ui.bindings.fields.setImageDrawable
import com.xm.zidonghua.core.ui.bindings.fields.setOnCheckedListener
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.core.ui.bindings.fields.setupDescriptions
import com.xm.zidonghua.core.ui.utils.NumberInputFilter
import com.xm.zidonghua.core.ui.utils.setDurationPreview
import com.xm.zidonghua.core.ui.views.itembrief.renderers.ClickDescription
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigActionClickBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.action.OnActionConfigCompleteListener
import com.xm.zidonghua.feature.smart.config.ui.action.click.offset.ClickOffsetDialog
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.selection.ScreenConditionSelectionDialog

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch

class ClickDialog(
    private val listener: OnActionConfigCompleteListener,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** The view model for this dialog. */
    private val viewModel: ClickViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { clickViewModel() },
    )

    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogConfigActionClickBinding

    private val optionsState = AdvancedOptionsState()
    private lateinit var advancedOptions: AdvancedOptions

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogConfigActionClickBinding.inflate(LayoutInflater.from(context)).apply {
            advancedOptions = AdvancedOptions(buttonMoreOptions, optionsSummary, advancedContent, optionsState)
            layoutTopBar.apply {
                dialogTitle.setText(R.string.dialog_title_click)

                buttonDismiss.setDebouncedOnClickListener { back() }
                buttonSave.apply {
                    visibility = View.VISIBLE
                    setDebouncedOnClickListener { onSaveButtonClicked() }
                }
                buttonDelete.apply {
                    visibility = View.VISIBLE
                    setDebouncedOnClickListener { onDeleteButtonClicked() }
                }
            }

            fieldRepeat.setupExecutionCount(R.string.ux_single_action_repeat,
                onCount = viewModel::setRepeatCount, onInfinite = viewModel::toggleInfiniteRepeat)
            fieldRepeat.setSupportingText(context.getString(R.string.ux_single_action_repeat_hint))
            hideSoftInputOnFocusLoss(fieldRepeat.textField)
            fieldRepeatDelay.apply {
                setLabel(R.string.execution_gesture_delay)
                textField.filters = arrayOf(NumberInputFilter(Long::class))
                setOnTextChangedListener { viewModel.setRepeatDelay(it.toString().toLongOrNull() ?: -1) }
            }
            hideSoftInputOnFocusLoss(fieldRepeatDelay.textField)

            fieldName.apply {
                setLabel(R.string.generic_name)
                setOnTextChangedListener { viewModel.setName(it.toString()) }
                textField.filters = arrayOf<InputFilter>(
                    InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length))
                )
            }
            hideSoftInputOnFocusLoss(fieldName.textField)

            fieldClickMode.apply {
                setTitle(context.getString(R.string.click_mode_title))
                setOnClickListener { debounceUserInteraction { showClickModeSelector() } }
            }

            fieldPressDuration.apply {
                textField.filters = arrayOf(NumberInputFilter(Long::class))
                setLabel(R.string.input_field_label_click_press_duration)
                setOnTextChangedListener {
                    viewModel.setPressDuration(it.toString().toLongOrNull())
                }
            }
            hideSoftInputOnFocusLoss(fieldPressDuration.textField)

            fieldClickType.apply {
                setTitle(context.getString(R.string.field_click_type_title))
                setupDescriptions(
                    listOf(
                        context.getString(R.string.field_click_type_desc_on_position),
                        context.getString(R.string.field_click_type_desc_on_condition),
                    )
                )
                setButtonConfig(
                    MultiStateButtonConfig(
                        icons = listOf(R.drawable.ic_click_on_condition, R.drawable.ic_condition),
                        labels = listOf(R.string.config_position_fixed, R.string.config_position_detected),
                        singleSelection = true,
                        selectionRequired = true,
                    )
                )
                setOnCheckedListener { checkedId ->
                    viewModel.setClickOnCondition(
                        if (checkedId == 0) Click.PositionType.USER_SELECTED
                        else Click.PositionType.ON_DETECTED_CONDITION
                    )
                }
            }

            fieldClickOffset.apply {
                setTitle(context.getString(R.string.field_click_offset_title))
                setOnClickListener { showClickOffsetDialog() }
            }
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.layoutTopBar.setDraftCompletion()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch { viewModel.isEditingAction.collect(::onActionEditingStateChanged) }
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

    private fun onSaveButtonClicked() {
        listener.onConfirmClicked()
        super.back()
    }

    private fun onDeleteButtonClicked() {
        context.showDeleteConfirmationDialog {
            listener.onDeleteClicked()
            super.back()
        }
    }

    private fun updateUi(state: ClickUiState?) {
        state ?: return

        viewBinding.apply {
            layoutTopBar.dialogTitle.text = state.clickModeSummary
            layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, state.canBeSaved)
            fieldRepeat.updateExecutionCount(state.repeatCount, state.isRepeatInfinite)
            fieldRepeatDelay.setText(state.repeatDelayMs.takeIf { it >= 0 }?.toString(), InputType.TYPE_CLASS_NUMBER)
            fieldRepeatDelay.textLayout.validationError = if (state.repeatDelayMs !in 0..3600000)
                context.getString(R.string.config_number_range, 0L, 3600000L) else null
            fieldRepeatDelay.textLayout.setDurationPreview(state.repeatDelayMs.takeIf { it >= 0 })
            fieldRepeatDelay.textLayout.helperText = listOfNotNull(fieldRepeatDelay.textLayout.helperText,
                context.getString(R.string.config_after_action_delay_hint)).joinToString(" · ")
            fieldName.setText(state.name)
            fieldName.setError(state.nameError)
            fieldPressDuration.setText(state.pressDuration, InputType.TYPE_CLASS_NUMBER)
            fieldPressDuration.textLayout.validationError = if (state.pressDurationError)
                context.getString(R.string.config_number_range, 1L, GESTURE_DURATION_MAX_VALUE) else null
            fieldPressDuration.textLayout.setDurationPreview(state.pressDuration?.toLongOrNull())
            fieldClickMode.setDescription(state.clickModeSummary)
        }

        viewModel.getEditedClick()?.let { advancedOptions.render(it.optionsSummary(context), !it.isRepeatConfigurationValid()) }

        updateClickPositionUiState(state.positionState)
    }

    private fun updateClickPositionUiState(state: ClickPositionUiState?) {
        state ?: return

        viewBinding.fieldClickType.apply {
            val checkIndex = if (state.positionType == Click.PositionType.USER_SELECTED) 0 else 1
            setChecked(checkIndex)
            setDescription(checkIndex)

            root.isVisible = state.isTypeFieldVisible
            viewBinding.dividerClickTypeBottom.isVisible = state.isTypeFieldVisible
        }

        viewBinding.fieldClickSelection.apply {
            setTitle(state.selectorTitle)
            setDescription(state.selectorDescription)
            setEnabled(state.isSelectorEnabled)
            setError(state.isSelectorInError)

            when (val visualization = state.selectorVisualization) {
                is Drawable -> setImageDrawable(visualization)
                is Bitmap -> setIconBitmap(visualization)
                else -> setImageDrawable(null)
            }

            when (state.positionType) {
                Click.PositionType.USER_SELECTED ->
                    setOnClickListener { debounceUserInteraction { showPositionSelector() } }
                Click.PositionType.ON_DETECTED_CONDITION ->
                    setOnClickListener { debounceUserInteraction { showConditionSelector() } }
            }
        }

        viewBinding.fieldClickOffset.apply {
            setEnabled(state.isClickOffsetEnabled)
            setDescription(state.clickOffsetDescription)

            root.isVisible = state.isClickOffsetVisible
            viewBinding.dividerClickOffset.isVisible = state.isClickOffsetVisible
        }
    }

    private fun showPositionSelector() {
        viewModel.getEditedClick()?.let { click ->
            overlayManager.navigateTo(
                context = context,
                newOverlay = PositionSelectorMenu(

                    itemBriefDescription = ClickDescription(
                        position = click.position?.toPointF(),
                        pressDurationMs = click.pressDuration ?: 1L,
                    ),
                    onConfirm = { description ->
                        (description as ClickDescription).position?.let {
                            viewModel.setPosition(it.toPoint())
                        }
                    },
                ),
                hideCurrent = true,
            )
        }
    }

    private fun showClickModeSelector() {
        viewBinding.root.clearFocus()
        overlayManager.navigateTo(
            context = context,
            newOverlay = ClickModeDialog(R.style.ScenarioConfigTheme, viewModel::selectClickMode),
            hideCurrent = false,
        )
    }

    private fun showConditionSelector() =
        overlayManager.navigateTo(
            context = context,
            newOverlay = ScreenConditionSelectionDialog(
                conditionList = viewModel.uiState.value?.availableConditions ?: emptyList(),
                onConditionSelected = viewModel::setConditionToBeClicked,
            ),
            hideCurrent = false,
        )

    private fun showClickOffsetDialog() =
        overlayManager.navigateTo(
            context = context,
            newOverlay = ClickOffsetDialog(),
            hideCurrent = false,
        )

    private fun onActionEditingStateChanged(isEditingAction: Boolean) {
        if (!isEditingAction) {
            Log.e(TAG, "Closing ClickDialog because there is no action edited")
            finish()
        }
    }
}

private const val TAG = "ClickDialog"
