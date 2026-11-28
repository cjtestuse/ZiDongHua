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
package com.xm.zidonghua.feature.smart.config.ui.copy.action

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.ui.utils.EditorListSpacing
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.implementation.CopyDialog
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.copy.fix.eventchildren.FixEventChildrenCopyDialog

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch

/**
 * [CopyDialog] implementation for displaying the whole list of actions for a copy.
 * @param onActionsCopied the listener called when the user select one or more Action.
 */
class ActionCopyDialog(
    private val onActionsCopied: (List<Action>) -> Unit,
) : CopyDialog(R.style.ScenarioConfigTheme) {

    /** View model for this content. */
    private val viewModel: ActionCopyViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { actionCopyViewModel() },
    )

    /** Adapter displaying the list of events. */
    private lateinit var actionCopyAdapter: ActionCopyAdapter

    override val titleRes: Int = R.string.copy_action
    override val searchHintRes: Int = R.string.search_view_hint_action_copy
    override val emptyRes: Int = R.string.message_empty_copy

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        actionCopyAdapter = ActionCopyAdapter (
            onActionSelected = { item, index ->
                debounceUserInteraction { viewModel.toggleCheckedForCopy(item.uiAction.action, index) }
            },
            onActionCheckboxClicked = { item, index -> viewModel.toggleCheckedForCopy(item.uiAction.action, index) }
        )

        viewBinding.layoutLoadableList.list.apply {
            addItemDecoration(EditorListSpacing(context, setOf(R.layout.item_list_header)))
            adapter = actionCopyAdapter
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::updateUiState)
            }
        }
    }

    private fun updateUiState(uiState: ActionCopyUiState?) {
        submitCopyList(actionCopyAdapter, uiState?.items,
            uiState?.items?.filterIsInstance<ActionCopyItem.ActionItem>()?.count { it.checked } ?: 0, uiState?.searchQuery)
    }

    override fun onSearchQueryChanged(newText: String?) {
        viewModel.updateSearchQuery(newText)
        if (::actionCopyAdapter.isInitialized) updateUiState(viewModel.uiState.value)
    }

    override fun onCopyClicked() {
        val copyActions = viewModel.getActionsCopy()
        if (copyActions.isEmpty()) return
        if (viewModel.actionCopyShouldWarnUser(copyActions)) {
            showCopyFixDialog(copyActions)
        } else {
            notifySelectionAndDestroy(copyActions)
        }
    }

    private fun showCopyFixDialog(actionsToCopy: List<Action>) {
        val dialogArg = viewModel.getFixEventDialogArgument(actionsToCopy) ?: return
        overlayManager.navigateTo(
            context = context,
            hideCurrent = false,
            newOverlay = FixEventChildrenCopyDialog(
                dialogArguments = dialogArg,
                onFixConfirmed = { event -> notifySelectionAndDestroy(event.actions) }
            )
        )
    }

    private fun notifySelectionAndDestroy(actionsToCopy: List<Action>) {
        viewModel.saveCopyActions(actionsToCopy)
        backAndThen { onActionsCopied(actionsToCopy) }
    }
}
