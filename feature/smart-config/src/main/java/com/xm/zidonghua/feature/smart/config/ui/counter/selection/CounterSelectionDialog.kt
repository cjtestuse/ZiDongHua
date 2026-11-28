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
package com.xm.zidonghua.feature.smart.config.ui.counter.selection

import com.xm.zidonghua.core.ui.bindings.dialogs.setBackNavigation

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.xm.zidonghua.core.ui.bindings.lists.reserveFloatingActionsSpace

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DividerItemDecoration
import com.xm.zidonghua.core.ui.bindings.lists.setEmptyText

import com.xm.zidonghua.core.ui.bindings.lists.updateState
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogBaseListBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.counter.creation.CounterCreationDialog

import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.launch

class CounterSelectionDialog(
    private val onCounterSelected: (String) -> Unit,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** The view model for this dialog. */
    private val viewModel: CounterSelectionViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { counterSelectionViewModel() },
    )
    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogBaseListBinding

    private lateinit var counterNameAdapter: CounterSelectionAdapter

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogBaseListBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                dialogTitle.setText(R.string.usability_select_counter)
                setBackNavigation()
                buttonDismiss.setDebouncedOnClickListener { back() }
            }

            floatingButtonsLayout.visibility = View.VISIBLE
            buttonNew.visibility = View.VISIBLE
            buttonNew.setDebouncedOnClickListener { showCounterCreationDialog() }

            counterNameAdapter = CounterSelectionAdapter { selectedCounter ->
                debounceUserInteraction {
                    backAndThen { onCounterSelected(selectedCounter.counterName) }
                }
            }

            layoutLoadableList.apply {
                list.reserveFloatingActionsSpace(inlineActions = true)
                setEmptyText(R.string.message_empty_counter_name_list_title, R.string.message_empty_counter_name_list_desc)
                list.adapter = counterNameAdapter
                list.addItemDecoration(DividerItemDecoration(context, DividerItemDecoration.VERTICAL))
            }
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.counterNames.collect(::updateCounterNames) }
            }
        }
    }

    private fun updateCounterNames(counterNames: List<CounterSelectionUiItem>) {
        viewBinding.layoutLoadableList.updateState(counterNames)
        counterNameAdapter.submitList(counterNames)
    }

    private fun showCounterCreationDialog() {
        overlayManager.navigateTo(
            context = context,
            newOverlay = CounterCreationDialog { name ->
                backAndThen { onCounterSelected(name) }
            },
            hideCurrent = false,
        )
    }
}
