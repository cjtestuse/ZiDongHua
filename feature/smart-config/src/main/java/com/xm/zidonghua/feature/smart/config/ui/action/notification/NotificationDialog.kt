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
package com.xm.zidonghua.feature.smart.config.ui.action.notification

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import android.text.InputFilter
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xm.zidonghua.core.common.actions.text.appendCounterReference

import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.bindings.dropdown.setSelectedItem
import com.xm.zidonghua.core.ui.bindings.fields.setOnCheckboxClickedListener
import com.xm.zidonghua.core.ui.bindings.fields.setTextValue
import com.xm.zidonghua.core.ui.bindings.fields.setup
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigActionNotificationBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.action.OnActionConfigCompleteListener
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.common.starters.newNotificationSettingsStarterOverlay
import com.xm.zidonghua.feature.smart.config.ui.counter.selection.CounterSelectionDialog

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch

class NotificationDialog(
    private val listener: OnActionConfigCompleteListener,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** The view model for this dialog. */
    private val viewModel: NotificationViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { notificationViewModel() },
    )

    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogConfigActionNotificationBinding

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogConfigActionNotificationBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                dialogTitle.setText(R.string.dialog_title_notification)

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

            fieldName.apply {
                setLabel(R.string.generic_name)
                textField.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length)))
                setOnTextChangedListener { viewModel.setName(it.toString()) }
            }
            hideSoftInputOnFocusLoss(fieldName.textField)

            fieldTextToWrite.apply {
                setup(
                    label = R.string.field_notification_message_text_label,
                    icon = R.drawable.ic_append_counter,
                    disableInputWithCheckbox = false,
                )
                textField.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(300))
                setOnTextChangedListener { text ->
                    viewModel.setNotificationMessage(text.toString())
                }
                setOnCheckboxClickedListener {
                    showCounterSelectionDialog { selectedCounter ->
                        val textToWrite = textField.text.toString().appendCounterReference(
                            counterName = selectedCounter,
                            atIndex = textField.selectionEnd,
                        )

                        viewModel.setNotificationMessage(textToWrite)
                        setTextValue(value = textToWrite, force = true)
                    }
                }
            }

            fieldDropdownChannelType.setItems(
                label = context.getString(R.string.field_dropdown_notification_importance_title),
                items = notificationImportanceItems,
                onItemSelected = viewModel::setNotificationImportance,
            )

            buttonNotificationSettings.apply {
                visibility = if (viewModel.shouldShowSettingsButton()) View.VISIBLE else View.GONE
                setDebouncedOnClickListener { showNotificationSettings() }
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
                launch { viewModel.uiState.collect(::onUiStateUpdated) }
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

    private fun onUiStateUpdated(uiState: NotificationDialogUiState?) {
        uiState ?: return

        viewBinding.apply {
            layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, uiState.canBeSaved)

            fieldName.setText(uiState.name)
            fieldName.setError(uiState.nameError)
            fieldTextToWrite.setTextValue(uiState.message)
            fieldTextToWrite.setError(uiState.message.isEmpty())
            fieldDropdownChannelType.setSelectedItem(uiState.importance)
        }
    }

    private fun showCounterSelectionDialog(onSelected: (String) -> Unit) {
        overlayManager.navigateTo(
            context = context,
            newOverlay = CounterSelectionDialog(onSelected),
            hideCurrent = true,
        )
    }

    private fun showNotificationSettings() {
        if (!viewModel.shouldShowSettingsButton()) return

        overlayManager.navigateTo(
            context = context,
            newOverlay = newNotificationSettingsStarterOverlay(context),
            hideCurrent = true,
        )
    }

    private fun onActionEditingStateChanged(isEditingAction: Boolean) {
        if (!isEditingAction) {
            Log.e(TAG, "Closing NotificationDialog because there is no action edited")
            finish()
        }
    }
}

private const val TAG = "PauseDialog"
