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
package com.xm.zidonghua.feature.smart.config.ui.action.brief

import com.xm.zidonghua.core.domain.model.action.Action

import com.xm.zidonghua.core.ui.bindings.dialogs.setBackNavigation

import com.xm.zidonghua.feature.smart.config.ui.recording.openInsertion
import com.xm.zidonghua.feature.smart.config.ui.recording.showInsertionMenu
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.core.common.overlays.dialog.implementation.confirmClearConfiguration
import com.xm.zidonghua.core.ui.bindings.buttons.QuickAction
import com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions
import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import com.xm.zidonghua.core.ui.utils.EditorListSpacing
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.common.overlays.menu.implementation.brief.ItemBrief
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonVisibility
import com.xm.zidonghua.core.ui.bindings.lists.setEmptyText
import com.xm.zidonghua.core.ui.bindings.lists.updateState
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogActionsBinding
import com.xm.zidonghua.feature.smart.config.databinding.ItemActionBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeSelectionDialog
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.UiAction

import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.launch
import java.util.Collections

class ActionsDialog(private val onClosed: (() -> Unit)? = null,
    @param:androidx.annotation.StringRes private val title: Int = R.string.menu_item_title_actions) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** View model for this content. */
    private val viewModel: SmartActionsBriefViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { smartActionsBriefViewModel() }
    )

    /** TouchHelper applied to [actionAdapter] allowing to drag and drop the items. */
    private val itemTouchHelper = ItemTouchHelper(ActionReorderTouchHelper())

    private lateinit var viewBinding: DialogActionsBinding
    private lateinit var actionAdapter: ActionAdapter
    private lateinit var listActions: EditorListActions
    private val selection = com.xm.zidonghua.feature.smart.config.ui.common.BatchSelection()
    private lateinit var batch: com.xm.zidonghua.feature.smart.config.ui.common.BatchEditor
    private var canCopy = false
    private val returnPosition = com.xm.zidonghua.feature.smart.config.ui.common.ListReturnPosition()
    private lateinit var timingHint: ActionTimingHint
    override fun onPause() { returnPosition.save(viewBinding.layoutLoadableList.list); super.onPause() }

    override fun onDestroy() { if (!isRecreatingView) onClosed?.invoke(); super.onDestroy() }

    override fun onCreateView(): ViewGroup {
        actionAdapter = ActionAdapter(
            actionClickedListener = ::onActionClicked,
            actionReorderListener = viewModel::updateActionOrder,
            selection = { batch.selected(it) },
            onSelect = { batch.toggle(it) },
            onDrag = { if (!batch.active) itemTouchHelper.startDrag(it) },
            onMore = { item, anchor ->
                anchor.showInsertionMenu({ actionAdapter.currentList.indexOfFirst { it.id == item.id }.takeIf { it >= 0 } },
                    { index, record -> debounceUserInteraction { openInsertion(false, index, record) } },
                    { confirmDelete(item) },
                    { debounceUserInteraction { copyAndEdit((item.data as UiAction).action) } })
            },
        )

        viewBinding = DialogActionsBinding.inflate(LayoutInflater.from(context)).apply {
            timingHint = ActionTimingHint(actionTimingHint, this@ActionsDialog, ::debounceUserInteraction, onLocate = { place ->
                val action = viewModel.editionRepository.editionState.getEditedEventActions<Action>().orEmpty().firstOrNull {
                    it.id == place.actionId || it.id == place.branch?.actionId }
                if (action != null && place.ruleId == viewModel.editionRepository.editionState.getEditedEvent()?.id) {
                    showActionConfigDialog(viewModel, action); true
                } else false
            })
            layoutTopBar.apply {
                setBackNavigation()
                setButtonVisibility(DialogNavigationButton.SAVE, View.GONE)
                setButtonVisibility(DialogNavigationButton.DELETE, View.GONE)
                dialogTitle.setText(title)

                buttonDismiss.setDebouncedOnClickListener { back() }
            }

            listActions = EditorListActions(layoutTopBar, creationButtons).apply {
                show(
                    create = QuickAction(R.string.create_action) { debounceUserInteraction { onCreateButtonClicked() } },
                    copy = QuickAction(R.string.copy_action, canCopy) { debounceUserInteraction { onCopyButtonClicked() } },
                    record = QuickAction(R.string.recording_action) { debounceUserInteraction { openInsertion(false, viewModel.currentActionCount(), true) } }
                        .takeIf { com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context) },
                    clear = QuickAction(R.string.configuration_clear, viewModel.currentActionCount() > 0) { debounceUserInteraction { confirmClear() } },
                    save = QuickAction(R.string.config_finish, false) { debounceUserInteraction { back() } },
                )
                reserveListSpace(layoutLoadableList.list)
            }

            batch = com.xm.zidonghua.feature.smart.config.ui.common.BatchEditor(batchEditor, selection, listActions,
                copy = viewModel.editionRepository::copyActions, delete = viewModel.editionRepository::deleteActions,
                move = { ids, destination -> viewModel.editionRepository.updateActionsOrder(
                    com.xm.zidonghua.feature.smart.config.domain.moveSelection(
                        viewModel.editionRepository.editionState.getEditedEventActions<com.xm.zidonghua.core.domain.model.action.Action>().orEmpty(), ids, destination) { it.id }) },
                undo = viewModel.editionRepository::undoActions,
                changed = { actionAdapter.notifyItemRangeChanged(0, actionAdapter.itemCount) },
            )
            layoutLoadableList.apply {
                setEmptyText(
                    id = R.string.message_empty_action_list_title,
                    secondaryId = if (com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) R.string.actions_empty_list_desc else R.string.actions_empty_manual_desc,
                )

                list.apply {
                    itemTouchHelper.attachToRecyclerView(this)
                    addItemDecoration(EditorListSpacing(context))
                    adapter = actionAdapter
                    layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
                }
            }
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.editionRepository.canUndoActions.collect(batch::undoAvailable) }
                launch { viewModel.canCopyActions.collect {
                    canCopy = it
                    listActions.copyEnabled = it
                } }
                launch { viewModel.actionBriefList.collect(::updateActionList) }
                launch { viewModel.actionsCanBeSaved.collect { listActions.saveEnabled = it } }
            }
        }
    }

    override fun back() { if (::batch.isInitialized && batch.exit()) return; super.back() }

    private fun onCreateButtonClicked() {
        overlayManager.navigateTo(
            context = context,
            newOverlay = ActionTypeSelectionDialog(
                choices = viewModel.actionTypeChoices.value,
                onChoiceSelectedListener = { choiceClicked ->
                    showActionConfigDialog(viewModel, viewModel.createAction(context, choiceClicked))
                },
            ),
        )
    }

    private fun onCopyButtonClicked() {
        showActionCopyDialog(viewModel)
    }

    private fun onActionClicked(item: ItemBrief) {
        if (batch.active) { batch.toggle(item.id); return }
        debounceUserInteraction { returnPosition.edit(item.id); showActionConfigDialog(viewModel, (item.data as UiAction).action) }
    }

    private fun copyAndEdit(source: com.xm.zidonghua.core.domain.model.action.Action) {
        val edition = dagger.hilt.EntryPoints.get(context.applicationContext,
            com.xm.zidonghua.feature.smart.config.ui.recording.RecordingEntryPoint::class.java).editionRepository()
        val copy = edition.editedItemsBuilder.createNewActionFrom(source)
        val configurator = object : ActionConfigurator by viewModel {
            override fun upsertEditedAction() { edition.insertEditedActionAfter(source.id) }
            override fun removeEditedAction() { edition.stopActionEdition() }
        }
        returnPosition.edit(copy.id)
        showActionConfigDialog(configurator, copy)
    }

    private fun confirmClear() {
        val count = viewModel.currentActionCount()
        if (count > 0) context.confirmClearConfiguration(
            R.string.clear_actions_title,
            context.getString(R.string.clear_actions_message, count),
            viewModel::clearActions,
        )
    }

    private fun confirmDelete(item: ItemBrief) {
        MaterialAlertDialogBuilder(context).setTitle(R.string.delete_action_title)
            .setMessage(R.string.delete_action_message)
            .setPositiveButton(R.string.delete_list_item) { _, _ ->
                if (actionAdapter.currentList.any { it.id == item.id }) {
                    viewModel.startActionEdition((item.data as UiAction).action)
                    viewModel.removeEditedAction(); viewModel.dismissEditedAction()
                }
            }.setNegativeButton(android.R.string.cancel, null).create().showAsOverlay()
    }

    @Suppress("UNCHECKED_CAST")
    private fun updateActionList(newItems: List<ItemBrief>?) {
        batch.update(newItems.orEmpty().map { it.id to (it.data as UiAction).name })
        timingHint.render(newItems.orEmpty().map { (it.data as UiAction).action })
        viewBinding.layoutLoadableList.apply {
            listActions.clearEnabled = !newItems.isNullOrEmpty()
            updateState(newItems)
            (list.adapter as ListAdapter<ItemBrief, RecyclerView.ViewHolder>).submitList(newItems) { returnPosition.submitted(list, newItems.orEmpty().map { it.id }) }
        }
    }
}

private class ActionAdapter(
    private val actionClickedListener: (ItemBrief) -> Unit,
    private val actionReorderListener: (List<ItemBrief>) -> Unit,
    private val onMore: (ItemBrief, View) -> Unit,
    private val selection: (com.xm.zidonghua.core.base.identifier.Identifier) -> Boolean?,
    private val onSelect: (com.xm.zidonghua.core.base.identifier.Identifier) -> Unit,
    private val onDrag: (RecyclerView.ViewHolder) -> Unit,
) : ListAdapter<ItemBrief, ActionItemBriefViewHolder>(ActionItemBriefDiffUtilCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ActionItemBriefViewHolder =
        ItemActionBinding.inflate(LayoutInflater.from(parent.context), parent, false).let { binding ->
            ActionItemBriefViewHolder(binding)
        }

    override fun onBindViewHolder(holder: ActionItemBriefViewHolder, position: Int) {
        holder.onBind(getItem(position), position, actionClickedListener, onMore, selection(getItem(position).id), onSelect, onDrag)
    }

    override fun onCurrentListChanged(previousList: MutableList<ItemBrief>, currentList: MutableList<ItemBrief>) {
        super.onCurrentListChanged(previousList, currentList)
        notifyItemRangeChanged(0, currentList.size, ORDER_CHANGED)
    }

    override fun onBindViewHolder(holder: ActionItemBriefViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == ORDER_CHANGED }) holder.bindOrder(getItem(position), position)
        else super.onBindViewHolder(holder, position, payloads)
    }

    private companion object { const val ORDER_CHANGED = "order_changed" }

    /**
     * Swap the position of two events in the list.
     *
     * @param from the position of the click to be moved.
     * @param to the new position of the click to be moved.
     */
    fun moveActions(from: Int, to: Int) {
        val newList = currentList.toMutableList()
        Collections.swap(newList, from, to)
        submitList(newList)
    }

    /** Notify for an item drag and drop completion. */
    fun notifyMoveFinished() {
        actionReorderListener(currentList)
    }
}

private object ActionItemBriefDiffUtilCallback: DiffUtil.ItemCallback<ItemBrief>() {
    override fun areItemsTheSame(
        oldItem: ItemBrief,
        newItem: ItemBrief,
    ): Boolean = oldItem.id == newItem.id

    @SuppressLint("DiffUtilEquals")
    override fun areContentsTheSame(
        oldItem: ItemBrief,
        newItem: ItemBrief,
    ): Boolean = oldItem.data == newItem.data
}

private class ActionItemBriefViewHolder(
    private val viewBinding: ItemActionBinding,
) : RecyclerView.ViewHolder(viewBinding.root) {

    @SuppressLint("ClickableViewAccessibility")
    fun onBind(item: ItemBrief, index: Int, itemClickedListener: (ItemBrief) -> Unit, onMore: (ItemBrief, View) -> Unit,
        selected: Boolean?, onSelect: (com.xm.zidonghua.core.base.identifier.Identifier) -> Unit, onDrag: (RecyclerView.ViewHolder) -> Unit) {
        viewBinding.apply {
            root.setOnClickListener { itemClickedListener(item) }
            root.setOnLongClickListener { onSelect(item.id); true }
            checkboxBatch.visibility = if (selected != null) View.VISIBLE else View.GONE
            checkboxBatch.isChecked = selected == true
            checkboxBatch.contentDescription = (item.data as UiAction).name
            checkboxBatch.setOnClickListener { onSelect(item.id) }
            btnReorder.visibility = if (selected == null) View.VISIBLE else View.INVISIBLE
            btnReorder.setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && selected == null) onDrag(this@ActionItemBriefViewHolder)
                false
            }

            val details = item.data as UiAction
            itemIcon.setImageResource(details.icon)
            bindOrder(item, index)
            itemDescription.text = details.description
            errorBadge.visibility = if (details.haveError) View.VISIBLE else View.GONE
            buttonMore.visibility = if (selected == null) View.VISIBLE else View.GONE
            buttonMore.setOnClickListener { onMore(item, it) }
        }
    }
    fun bindOrder(item: ItemBrief, index: Int) {
        viewBinding.itemName.text = itemView.context.getString(R.string.ordered_list_name, index + 1, (item.data as UiAction).name)
    }
}

private class ActionReorderTouchHelper
    : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {

    override fun isLongPressDragEnabled() = false

    /** Tells if the user is currently dragging an item. */
    private var isDragging: Boolean = false

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        isDragging = true

        (recyclerView.adapter as ActionAdapter).moveActions(
            viewHolder.bindingAdapterPosition,
            target.bindingAdapterPosition
        )
        return true
    }

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        // Nothing do to
    }

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)

        if (isDragging) {
            (recyclerView.adapter as ActionAdapter).notifyMoveFinished()
            isDragging = false
        }
    }
}
