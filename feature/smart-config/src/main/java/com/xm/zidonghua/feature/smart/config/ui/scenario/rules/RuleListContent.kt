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
package com.xm.zidonghua.feature.smart.config.ui.scenario.rules

import com.xm.zidonghua.feature.smart.config.ui.recording.openInsertion
import com.xm.zidonghua.feature.smart.config.ui.recording.showInsertionMenu
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.feature.smart.config.ui.common.showRecentRunResult
import com.xm.zidonghua.feature.smart.config.ui.common.rootActionFor
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.xm.zidonghua.core.common.overlays.dialog.implementation.confirmClearConfiguration
import com.xm.zidonghua.core.ui.bindings.buttons.QuickAction
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xm.zidonghua.core.ui.utils.EditorListSpacing
import androidx.recyclerview.widget.ItemTouchHelper

import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialogContent
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.viewModels
import com.xm.zidonghua.core.ui.bindings.lists.setEmptyText
import com.xm.zidonghua.core.ui.bindings.lists.updateState
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.event.EventDialog
import com.xm.zidonghua.feature.smart.config.ui.copy.event.EventCopyDialog
import com.xm.zidonghua.feature.smart.config.databinding.ContentRuleListBinding
import com.xm.zidonghua.feature.smart.config.ui.counter.config.CountersConfigDialog
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.UiRule

import kotlinx.coroutines.launch

class RuleListContent(appContext: Context) : NavBarDialogContent(appContext) {

    /** View model for this content. */
    private val viewModel: RuleListViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { imageEventListViewModel() },
    )

    /** TouchHelper applied to [eventAdapter] allowing to drag and drop the items. */
    private val itemTouchHelper = ItemTouchHelper(ImageEventReorderTouchHelper())

    /** View binding for all views in this content. */
    private lateinit var viewBinding: ContentRuleListBinding
    /** Adapter for the list of events. */
    private lateinit var eventAdapter: RuleListAdapter
    private val selection = com.xm.zidonghua.feature.smart.config.ui.common.BatchSelection()
    private lateinit var batch: com.xm.zidonghua.feature.smart.config.ui.common.BatchEditor
    private var canCopy = false
    private val returnPosition = com.xm.zidonghua.feature.smart.config.ui.common.ListReturnPosition()
    private lateinit var timingHint: com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionTimingHint

    override fun onCreateView(container: ViewGroup): ViewGroup {
        eventAdapter = RuleListAdapter(
            itemClickedListener = ::onEventItemClicked,
            itemReorderListener = viewModel::updateEventsPriority,
            selection = { batch.selected(it) }, onSelect = { batch.toggle(it) },
            onDrag = { if (!batch.active) itemTouchHelper.startDrag(it) },
            onMore = { item, anchor ->
                anchor.showInsertionMenu({ viewModel.indexOf(item) },
                    { index, record -> debounceUserInteraction { dialogController.openInsertion(true, index, record) } },
                    { confirmDelete(item) },
                    { debounceUserInteraction { showEventConfigDialog(viewModel.copyRule(item), item) } })
            },
        )

        viewBinding = ContentRuleListBinding.inflate(LayoutInflater.from(context), container, false).apply {
            compactLandscapeTools()
            batch = com.xm.zidonghua.feature.smart.config.ui.common.BatchEditor(batchEditor, selection, dialogController.listActions,
                copy = viewModel.editionRepository::copyRules, delete = viewModel.editionRepository::deleteRules,
                move = { ids, destination -> viewModel.editionRepository.updateRulesOrder(
                    com.xm.zidonghua.feature.smart.config.domain.moveSelection(viewModel.editionRepository.editionState.getAllEditedEvents(), ids, destination) { it.id }) },
                undo = viewModel.editionRepository::undoRules,
                changed = {
                    setLandscapeSelection(selection.active)
                    eventAdapter.notifyItemRangeChanged(0, eventAdapter.itemCount)
                },
            )
            timingHint = com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionTimingHint(actionTimingHint,
                dialogController, ::debounceUserInteraction, sceneMode = true,
                edition = viewModel.editionRepository, lifecycleOwner = this@RuleListContent, onLocate = { place ->
                    val rule = viewModel.editionRepository.editionState.getAllEditedEvents().firstOrNull { it.id == place.ruleId }
                    if (rule != null) { showEventConfigDialog(rule, initialActionId = place.branch?.actionId ?: place.actionId); true } else false
                })
            buttonCounters.setOnClickListener { debounceUserInteraction {
                dialogController.overlayManager.navigateTo(context, CountersConfigDialog())
            } }
            loadableList.setEmptyText(
                id = R.string.rules_empty_title,
                secondaryId = if (com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) R.string.rules_empty_desc else R.string.rules_empty_manual_desc,
            )
            loadableList.list.apply {
                addItemDecoration(EditorListSpacing(context))
                itemTouchHelper.attachToRecyclerView(this)
                adapter = eventAdapter
            }
        }

        return viewBinding.root
    }

    override fun onViewCreated() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.editionRepository.canUndoRules.collect(batch::undoAvailable) }
                launch { viewModel.copyButtonIsVisible.collect {
                    canCopy = it
                    dialogController.listActions.copyEnabled = it
                } }
                launch { viewModel.eventsItems.collect(::updateEventList) }
                launch { viewModel.counterCount.collect { count ->
                    viewBinding.buttonCounters.text = context.getString(R.string.config_counter_count, count)
                } }
            }
        }
    }

    override fun onStart() {
        lifecycleScope.launch {
            val sceneId = viewModel.editionRepository.editionState.getScenario()?.id?.databaseId ?: return@launch
            val run = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.xm.zidonghua.core.processing.domain.RecentRunStore(context).get(sceneId) }
            viewBinding.buttonRunResult.visibility = if (run != null) View.VISIBLE else View.GONE
            viewBinding.buttonRunResult.setOnClickListener {
                context.showRecentRunResult(run, viewModel.editionRepository.editionState.getAllEditedEvents(), overlay = true,
                    onClear = { lifecycleScope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.xm.zidonghua.core.processing.domain.RecentRunStore(context).remove(sceneId) }
                        viewBinding.buttonRunResult.visibility = View.GONE
                    } }) { ruleId, actionId ->
                    openRunTarget(ruleId, actionId)
                }
            }
            com.xm.zidonghua.feature.smart.config.ui.common.RunResultNavigation.take(sceneId)?.let {
                openRunTarget(it.ruleId, it.actionId)
            }
        }
        dialogController.listActions.onSelectionBack = batch::exit
        dialogController.listActions.apply {
            show(
                create = QuickAction(R.string.create_rule) { debounceUserInteraction { showEventConfigDialog(viewModel.createNewEvent(context)) } },
                copy = QuickAction(R.string.copy_rule, canCopy) { debounceUserInteraction { showEventCopyDialog() } },
                record = QuickAction(R.string.recording_rule) { debounceUserInteraction { dialogController.openInsertion(true, viewModel.currentRuleCount(), true) } }
                    .takeIf { com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context) },
                clear = QuickAction(R.string.configuration_clear, viewModel.currentRuleCount() > 0) { debounceUserInteraction { confirmClear() } },
            )
            reserveListSpace(viewBinding.loadableList.list)
        }
    }

    override fun onStop() { batch.exit(); returnPosition.save(viewBinding.loadableList.list); dialogController.listActions.hide() }

    private fun confirmClear() {
        val count = viewModel.currentRuleCount()
        if (count > 0) context.confirmClearConfiguration(
            R.string.configuration_clear_rules_title,
            context.getString(R.string.configuration_clear_rules_message, count),
            viewModel::clearRules,
        )
    }

    private fun onEventItemClicked(event: RuleEvent) {
        if (batch.active) { batch.toggle(event.id); return }
        debounceUserInteraction {
            showEventConfigDialog(event)
        }
    }

    private fun updateEventList(newItems: List<UiRule>?) {
        batch.update(newItems.orEmpty().map { it.event.id to it.name })
        timingHint.render()
        viewBinding.loadableList.updateState(newItems)
        eventAdapter.submitList(newItems) { returnPosition.submitted(viewBinding.loadableList.list, newItems.orEmpty().map { it.event.id }) }
        dialogController.listActions.clearEnabled = !newItems.isNullOrEmpty()
    }

    private fun confirmDelete(event: RuleEvent) {
        MaterialAlertDialogBuilder(context).setTitle(R.string.delete_rule_title)
            .setMessage(R.string.delete_rule_message)
            .setPositiveButton(R.string.delete_list_item) { _, _ -> viewModel.removeRule(event) }
            .setNegativeButton(android.R.string.cancel, null).create().showAsOverlay()
    }

    /** Opens the dialog allowing the user to copy an event. */
    private fun showEventCopyDialog() {
        dialogController.overlayManager.navigateTo(
            context = context,
            newOverlay = EventCopyDialog(
                onEventsSelected = { events ->
                    if (events.size != 1) return@EventCopyDialog
                    showEventConfigDialog(events[0])
                },
            ),
        )
    }

    /** Opens the dialog allowing the user to add a new event. */
    private fun openRunTarget(ruleId: Long, actionId: Long?) {
        val rule = viewModel.editionRepository.editionState.getAllEditedEvents().firstOrNull { it.getValidId() == ruleId }
        val action = actionId?.let { rule?.rootActionFor(it) }
        if (rule == null || actionId != null && action == null) {
            android.widget.Toast.makeText(context,R.string.productivity_run_missing,android.widget.Toast.LENGTH_LONG).show(); return
        }
        showEventConfigDialog(rule, initialActionId = action?.id)
    }

    private fun showEventConfigDialog(item: RuleEvent, source: RuleEvent? = null,
        initialActionId: com.xm.zidonghua.core.base.identifier.Identifier? = null) {
        returnPosition.edit(item.id)
        viewModel.startEventEdition(item)

        dialogController.overlayManager.navigateTo(
            context = context,
            newOverlay = EventDialog(
                initialActionId = initialActionId,
                onConfigComplete = { if (source == null) viewModel.saveEventEdition() else viewModel.saveCopiedRule(source) },
                onDelete = { if (source == null) viewModel.deleteEditedEvent() else viewModel.dismissEditedEvent() },
                onDismiss = viewModel::dismissEditedEvent,
            ),
            hideCurrent = true,
        )
    }
}
