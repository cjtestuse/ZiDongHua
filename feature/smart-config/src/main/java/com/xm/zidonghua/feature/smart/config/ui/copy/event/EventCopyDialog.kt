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
package com.xm.zidonghua.feature.smart.config.ui.copy.event

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.ui.utils.EditorListSpacing
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.implementation.CopyDialog
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.copy.fix.event.FixEventsCopyDialog

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch

class EventCopyDialog(
    private val onEventsSelected: (List<RuleEvent>) -> Unit,
) : CopyDialog(R.style.ScenarioConfigTheme) {

    /** View model for this content. */
    private val viewModel: EventCopyViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { eventCopyModel() },
    )
    /** Adapter displaying the list of events. */
    private lateinit var eventCopyAdapter: EventCopyAdapter

    override val titleRes: Int = R.string.copy_rule
    override val searchHintRes: Int = R.string.search_view_hint_event_copy
    override val emptyRes: Int = R.string.message_empty_copy

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        eventCopyAdapter = EventCopyAdapter(
            onEventSelected = { item -> debounceUserInteraction { onEventClicked(item) } },
            onEventCheckboxClicked = { item -> viewModel.toggleCheckedForCopy(item)}
        )

        viewBinding.layoutLoadableList.list.apply {
            addItemDecoration(EditorListSpacing(context, setOf(R.layout.item_list_header)))
            adapter = eventCopyAdapter
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::updateEventList)
            }
        }
    }

    private fun updateEventList(state: EventCopyUiState?) {
        submitCopyList(eventCopyAdapter, state?.items,
            state?.items?.filterIsInstance<EventCopyItem.EventItem>()?.count { it.checked } ?: 0, state?.searchQuery)
    }

    override fun onSearchQueryChanged(newText: String?) {
        viewModel.updateSearchQuery(newText)
        // A quick round trip can leave the model's current result unchanged.
        // Reuse it only if its query matches; submitCopyList rejects older inputs.
        if (::eventCopyAdapter.isInitialized) updateEventList(viewModel.uiState.value)
    }

    private fun onEventClicked(event: RuleEvent) {
        viewModel.toggleCheckedForCopy(event)
    }

    override fun onCopyClicked() {
        val copyEvents = viewModel.getEventsCopy()
        if (copyEvents.isEmpty()) return
        if (viewModel.eventsCopyShouldWarnUser(copyEvents)) {
            showCopyFixDialog(copyEvents)
        } else {
            notifySelectionAndDestroy(copyEvents)
        }
    }

    private fun showCopyFixDialog(eventsToCopy: List<RuleEvent>) {
        overlayManager.navigateTo(
            context = context,
            hideCurrent = false,
            newOverlay = FixEventsCopyDialog(
                eventsToCopy = eventsToCopy,
                onFixConfirmed = ::notifySelectionAndDestroy,
            )
        )
    }

    private fun notifySelectionAndDestroy(eventsToCopy: List<RuleEvent>) {
        viewModel.saveCopyEvents(eventsToCopy)
        backAndThen { onEventsSelected(eventsToCopy) }
    }
}
