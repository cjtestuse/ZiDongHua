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
package com.xm.zidonghua.scenarios.creation

import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.view.KeyEvent
import android.widget.Toast
import android.widget.ArrayAdapter
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager

import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.databinding.IncludeInputFieldDropdownBinding
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputBinding
import com.xm.zidonghua.databinding.DialogScenarioCreationBinding

import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import dagger.hilt.android.AndroidEntryPoint

import kotlinx.coroutines.launch

@AndroidEntryPoint
class ScenarioCreationDialog : DialogFragment() {

    companion object {
        /** Tag for scenario creation dialog fragment. */
        const val FRAGMENT_TAG = "ScenarioCreationDialog"

        private const val ARG_IS_EDIT_MODE = "arg_is_edit_mode"
        private const val ARG_SCENARIO_ID = "arg_scenario_id"
        private const val ARG_INITIAL_NAME = "arg_initial_name"
        private const val ARG_INITIAL_GROUP_NAME = "arg_initial_group_name"

        fun newInstance(initialGroupName: String?): ScenarioCreationDialog =
            ScenarioCreationDialog().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_IS_EDIT_MODE, false)
                    putString(ARG_INITIAL_GROUP_NAME, initialGroupName)
                }
            }

        fun newEditInstance(
            scenarioId: Long,
            initialName: String,
            initialGroupName: String?,
        ): ScenarioCreationDialog = ScenarioCreationDialog().apply {
            arguments = Bundle().apply {
                putBoolean(ARG_IS_EDIT_MODE, true)
                putLong(ARG_SCENARIO_ID, scenarioId)
                putString(ARG_INITIAL_NAME, initialName)
                putString(ARG_INITIAL_GROUP_NAME, initialGroupName)
            }
        }
    }

    private val isEditMode: Boolean
        get() = arguments?.getBoolean(ARG_IS_EDIT_MODE) == true

    private val editScenarioId: Long
        get() = arguments?.getLong(ARG_SCENARIO_ID) ?: 0L

    private val initialScenarioName: String?
        get() = arguments?.getString(ARG_INITIAL_NAME)

    private val initialGroupName: String?
        get() = arguments?.getString(ARG_INITIAL_GROUP_NAME)

    private val dialogTitleRes: Int
        get() = if (isEditMode) R.string.product_edit_info else R.string.dialog_title_add_scenario


    private fun configureInitialState() {
        if (isEditMode) {
            viewModel.setEditionScenario(
                scenarioId = editScenarioId,
                scenarioName = initialScenarioName.orEmpty(),
                groupName = initialGroupName,
            )
        } else {
            initialGroupName?.let(viewModel::setInitialGroup)
        }
    }

    private fun bindViewModelState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.saveErrors.collect { Toast.makeText(requireContext(), R.string.scenario_operation_save_failed, Toast.LENGTH_LONG).show() } }
                launch { viewModel.name.collect(::setInitialScenarioName) }
                launch { viewModel.nameError.collect(viewBinding.scenarioNameInputLayout::setError) }
                if (isEditMode) {
                    launch { viewModel.availableGroups.collect(::updateAvailableGroups) }
                    launch { viewModel.selectedGroupName.collect(::updateSelectedGroup) }
                }
                launch { viewModel.creationState.collect(::updateCreationState) }
            }
        }
    }

    private val viewModel: ScenarioCreationViewModel by viewModels()
    /** The view binding on the views of this dialog. */
    private lateinit var viewBinding: DialogScenarioCreationBinding
    /** The Android InputMethodManger, for managing the keyboard dismiss. */
    private lateinit var inputMethodManager: InputMethodManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        inputMethodManager = requireContext().getSystemService(InputMethodManager::class.java)
        configureInitialState()
        bindViewModelState()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        viewBinding = DialogScenarioCreationBinding.inflate(layoutInflater).apply {
            layoutTopBar.root.background = null
            layoutTopBar.initTopBar()
            scenarioNameInputLayout.initScenarioNameField()
            if (isEditMode) {
                scenarioGroupInputLayout.root.visibility = View.VISIBLE
                scenarioGroupInputLayout.initScenarioGroupField()
            }
        }

        return createDialog(viewBinding.root)
    }

    private fun createDialog(root: View): BottomSheetDialog =
        BottomSheetDialog(requireContext()).apply {
            setContentView(root)
            setCancelable(false)
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    this@ScenarioCreationDialog.dismiss()
                    true
                } else false
            }

            create()
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }

    private fun IncludeDialogNavigationTopBarBinding.initTopBar() {
        dialogTitle.setText(dialogTitleRes)

        buttonDismiss.apply {
            visibility = View.VISIBLE
            setOnClickListener { dismiss() }
        }
        buttonSave.apply {
            visibility = View.VISIBLE
            setOnClickListener { viewModel.saveScenario() }
        }
        buttonDelete.visibility = View.GONE
    }

    private fun IncludeFieldTextInputBinding.initScenarioNameField() {
        setLabel(R.string.input_field_label_scenario_name)
        setOnTextChangedListener { viewModel.setName(it.toString()) }
        textField.filters = arrayOf<InputFilter>(
            InputFilter.LengthFilter(requireContext().resources.getInteger(R.integer.name_max_length))
        )
    }

    private fun IncludeInputFieldDropdownBinding.initScenarioGroupField() {
        textLayout.hint = getString(R.string.input_field_label_scenario_group)
        textField.setOnClickListener { textField.showDropDown() }
        textField.setOnItemClickListener { parent, _, position, _ ->
            val selectedGroup = parent.getItemAtPosition(position) as String
            viewModel.setSelectedGroup(selectedGroup)
        }
    }


    private fun setInitialScenarioName(name: String?) {
        viewBinding.scenarioNameInputLayout.setText(name)
    }

    private fun updateAvailableGroups(groups: List<String>) {
        viewBinding.scenarioGroupInputLayout.textField.setAdapter(
            ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, groups),
        )
    }

    private fun updateSelectedGroup(groupName: String) {
        viewBinding.scenarioGroupInputLayout.textField.setText(groupName, false)
    }


    private fun updateCreationState(state: CreationState) {
        val editable = state != CreationState.CREATING && state != CreationState.SAVED
        viewBinding.scenarioNameInputLayout.textField.isEnabled = editable
        viewBinding.scenarioGroupInputLayout.textField.isEnabled = editable
        viewBinding.layoutTopBar.apply {
            when (state) {
                CreationState.CONFIGURING_INVALID ->
                    setButtonEnabledState(DialogNavigationButton.SAVE, false)
                CreationState.CONFIGURING ->
                    setButtonEnabledState(DialogNavigationButton.SAVE, true)
                CreationState.CREATING ->
                    setButtonEnabledState(DialogNavigationButton.SAVE, false)
                CreationState.SAVED -> {
                    dismiss()
                }
            }
        }
    }
}
