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
package com.xm.zidonghua.scenarios.list.copy

import android.app.Dialog
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.WindowManager

import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.databinding.DialogScenarioCopyBinding

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ScenarioCopyDialog : DialogFragment() {

    companion object {

        /** Tag for copy fragment. */
        const val FRAGMENT_TAG_COPY_DIALOG = "ScenarioCopyDialog"
        /** Key for this fragment argument. Tells the database identifier of the scenario to copy (Long). */
        private const val FRAGMENT_ARG_KEY_SCENARIO_ID = ":copy:fragment_args_key_scenario_id"
        /** Key for this fragment argument. Tells the type of scenario to copy. */
        /** Key for this fragment argument. Contains the default name for the copy. (String). */
        private const val FRAGMENT_ARG_KEY_DEFAULT_COPY_NAME = ":copy:fragment_args_key_default_copy_name"

        /**
         * Creates a new instance of this fragment.
         * @param scenarioId database identifier for the scenario to copy.
         * @param type the type of scenario to copy.
         * @param defaultName name for the copy, can be null.
         * @return the new fragment.
         */
        fun newInstance(
            scenarioId: Long,
            defaultName: String? = null,
        ) = ScenarioCopyDialog().apply {
            arguments = Bundle().apply {
                putLong(FRAGMENT_ARG_KEY_SCENARIO_ID, scenarioId)
                defaultName?.let {
                    putString(FRAGMENT_ARG_KEY_DEFAULT_COPY_NAME, defaultName)
                }
            }
        }
    }

    /** The view model containing the backup state. */
    private val viewModel: ScenarioCopyViewModel by viewModels()
    /** The view binding on the views of this dialog.*/
    private lateinit var viewBinding: DialogScenarioCopyBinding

    private val scenarioId: Long by lazy { requireArguments().getLong(FRAGMENT_ARG_KEY_SCENARIO_ID) }
    private val defaultName: String by lazy { requireArguments().getString(FRAGMENT_ARG_KEY_DEFAULT_COPY_NAME) ?: "" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.copyNameError.collect(viewBinding.fieldScenarioName::setError) }
                launch { viewModel.isCopying.collect { copying ->
                    (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !copying
                    viewBinding.fieldScenarioName.textField.isEnabled = !copying
                } }
                launch { viewModel.copyErrors.collect { Toast.makeText(requireContext(), R.string.scenario_operation_copy_failed, Toast.LENGTH_LONG).show() } }
            }
        }
        viewModel.setCopyName(defaultName)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        viewBinding = DialogScenarioCopyBinding.inflate(layoutInflater).apply {
            fieldScenarioName.apply {
                setLabel(R.string.input_field_label_scenario_name)
                setText(defaultName, InputType.TYPE_CLASS_TEXT)
                setOnTextChangedListener { viewModel.setCopyName(it.toString()) }
                textField.filters = arrayOf<InputFilter>(
                    InputFilter.LengthFilter(requireContext().resources.getInteger(R.integer.name_max_length))
                )
            }
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.scenario_copy_title)
            .setView(viewBinding.root)
            .setCancelable(false)
            .setPositiveButton(R.string.product_copy, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        return dialog
    }

    override fun onStart() {
        super.onStart()

        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { onConfirm() }
        viewBinding.fieldScenarioName.textField.requestFocus()
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }

    private fun onConfirm() {
        viewModel.copyScenario(scenarioId) {
            dismiss()
        }
    }
}
