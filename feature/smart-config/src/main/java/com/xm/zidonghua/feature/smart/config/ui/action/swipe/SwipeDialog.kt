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
package com.xm.zidonghua.feature.smart.config.ui.action.swipe

import com.xm.zidonghua.core.ui.validation.validationError

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.core.ui.bindings.fields.setupExecutionCount
import com.xm.zidonghua.core.ui.bindings.fields.updateExecutionCount
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import com.xm.zidonghua.feature.smart.config.ui.common.AdvancedOptions
import com.xm.zidonghua.feature.smart.config.ui.common.AdvancedOptionsState
import com.xm.zidonghua.feature.smart.config.ui.common.optionsSummary

import android.text.InputFilter
import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.toPoint
import androidx.core.graphics.toPointF

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.common.actions.GESTURE_DURATION_MAX_VALUE
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setSupportingText
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.utils.NumberInputFilter
import com.xm.zidonghua.core.ui.utils.setDurationPreview
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigActionSwipeBinding
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.common.overlays.menu.implementation.PositionSelectorMenu
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.fields.setDescription
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.core.ui.views.itembrief.renderers.SwipeDescription
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.action.OnActionConfigCompleteListener
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch

class SwipeDialog(
    private val listener: OnActionConfigCompleteListener,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** The view model for this dialog. */
    private val viewModel: SwipeViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { swipeViewModel() },
    )

    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogConfigActionSwipeBinding

    private val optionsState = AdvancedOptionsState()
    private lateinit var advancedOptions: AdvancedOptions

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogConfigActionSwipeBinding.inflate(LayoutInflater.from(context)).apply {
            advancedOptions = AdvancedOptions(buttonMoreOptions, optionsSummary, advancedContent, optionsState)
            layoutTopBar.apply {
                dialogTitle.setText(R.string.dialog_title_swipe)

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

            fieldSwipeDuration.apply {
                textField.filters = arrayOf(NumberInputFilter(Long::class))
                setLabel(R.string.input_field_label_swipe_duration)
                setOnTextChangedListener {
                    viewModel.setSwipeDuration(it.toString().toLongOrNull())
                }
            }
            hideSoftInputOnFocusLoss(fieldSwipeDuration.textField)

            fieldSelectionSwipePosition.apply {
                setTitle(context.getString(R.string.field_swipe_positions_title))
                setOnClickListener { debounceUserInteraction { showPositionSelector() } }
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
        viewModel.saveLastConfig()
        listener.onConfirmClicked()
        super.back()
    }

    private fun onDeleteButtonClicked() {
        context.showDeleteConfirmationDialog {
            listener.onDeleteClicked()
            super.back()
        }
    }

    private fun updateUi(state: SwipeUiState?) {
        state ?: return

        viewBinding.apply {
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
            fieldSwipeDuration.setText(state.swipeDuration, InputType.TYPE_CLASS_NUMBER)
            fieldSwipeDuration.textLayout.validationError = if (state.swipeDurationError)
                context.getString(R.string.config_number_range, 1L, GESTURE_DURATION_MAX_VALUE) else null
            fieldSwipeDuration.textLayout.setDurationPreview(state.swipeDuration?.toLongOrNull())
            fieldSelectionSwipePosition.setDescription(state.positionsDescription)
            fieldSelectionSwipePosition.setError(state.positionsError)
            viewModel.getEditedSwipe()?.let { advancedOptions.render(it.optionsSummary(context), !it.isRepeatConfigurationValid()) }

        }
    }

    private fun showPositionSelector() {
        viewModel.getEditedSwipe()?.let { swipe ->
            overlayManager.navigateTo(
                context = context,
                newOverlay = PositionSelectorMenu(

                    itemBriefDescription = SwipeDescription(
                        from = swipe.from?.toPointF(),
                        to = swipe.to?.toPointF(),
                        swipeDurationMs = swipe.swipeDuration ?: 250L,
                    ),
                    onConfirm = { description ->
                        (description as SwipeDescription).let { swipeDesc ->
                            viewModel.setPositions(swipeDesc.from!!.toPoint(), swipeDesc.to!!.toPoint())
                        }
                    },
                ),
                hideCurrent = true,
            )
        }
    }

    private fun onActionEditingStateChanged(isEditingAction: Boolean) {
        if (!isEditingAction) {
            Log.e(TAG, "Closing SwipeDialog because there is no action edited")
            finish()
        }
    }
}

private const val TAG = "SwipeDialog"
