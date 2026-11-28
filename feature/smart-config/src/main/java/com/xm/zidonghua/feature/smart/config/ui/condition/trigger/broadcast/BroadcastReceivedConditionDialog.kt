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
package com.xm.zidonghua.feature.smart.config.ui.condition.trigger.broadcast

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import android.text.InputFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setSupportingText
import com.xm.zidonghua.core.ui.bindings.fields.setOnCheckboxClickedListener
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.bindings.fields.setTextValue
import com.xm.zidonghua.core.ui.bindings.fields.setup
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigConditionBroadcastBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.intent.IntentActionsSelectionDialog
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.broadcastActionText
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.OnConditionConfigCompleteListener

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch

class BroadcastReceivedConditionDialog(
    private val listener: OnConditionConfigCompleteListener,
    private val purpose: com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose = com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose.START,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** The view model for this dialog. */
    private val viewModel: BroadcastReceivedConditionViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { broadcastReceivedConditionViewModel() },
    )
    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogConfigConditionBroadcastBinding

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogConfigConditionBroadcastBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                dialogTitle.text = purpose.editorTitle(context, R.string.dialog_title_broadcast_received)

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
                    setDebouncedOnClickListener {
                        context.showDeleteConfirmationDialog {
                            listener.onDeleteClicked()
                            super.back()
                        }
                    }
                }
            }

            fieldName.apply {
                setLabel(R.string.generic_name)
                setOnTextChangedListener { viewModel.setName(it.toString()) }
                textField.filters = arrayOf<InputFilter>(
                    InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length))
                )
            }
            hideSoftInputOnFocusLoss(fieldName.textField)

            editBroadcastAction.apply {
                setup(R.string.field_intent_broadcast_action_label, R.drawable.ic_search, false)
                setOnTextChangedListener {
                    val action = it.toString()
                    viewModel.setIntentAction(action)
                    showActionDescription(action)
                }
                textField.filters = arrayOf<InputFilter>(
                    InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length))
                )
                setOnCheckboxClickedListener { showBroadcastActionSelectionDialog() }
            }
            hideSoftInputOnFocusLoss(editBroadcastAction.textField)
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.layoutTopBar.setDraftCompletion()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch { viewModel.isEditingCondition.collect(::onConditionEditingStateChanged) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.name.collect(viewBinding.fieldName::setText) }
                launch { viewModel.nameError.collect(viewBinding.fieldName::setError)}
                launch { viewModel.intentAction.collect { action ->
                    viewBinding.editBroadcastAction.setTextValue(action)
                    showActionDescription(action)
                } }
                launch { viewModel.intentActionError.collect(viewBinding.editBroadcastAction::setError)}
                launch { viewModel.conditionCanBeSaved.collect(::updateSaveButton) }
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

    private fun updateSaveButton(canBeSaved: Boolean) {
        viewBinding.layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, canBeSaved)
    }

    private fun showActionDescription(action: String?) {
        viewBinding.editBroadcastAction.setSupportingText(action?.broadcastActionText()?.let { text ->
            context.getString(text.title) + "：" + context.getString(text.summary)
        })
    }

    private fun showBroadcastActionSelectionDialog() {
        overlayManager.navigateTo(
            context = context,
            newOverlay = IntentActionsSelectionDialog(
                currentAction = viewModel.getIntentAction(),
                onConfigComplete = { newAction ->
                    viewModel.setIntentAction(newAction ?: "")
                    viewBinding.editBroadcastAction.textField.setText(newAction)
                    showActionDescription(newAction)
                },
                forBroadcastReception = true,
            ),
            hideCurrent = true,
        )
    }

    private fun onConditionEditingStateChanged(isEditing: Boolean) {
        if (!isEditing) finish()
    }
}
