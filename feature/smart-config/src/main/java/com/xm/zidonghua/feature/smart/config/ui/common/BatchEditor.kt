package com.xm.zidonghua.feature.smart.config.ui.common

import android.view.View
import android.widget.Toast
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeBatchEditorBinding

internal class BatchSelection {
    var active = false
    val ids = linkedSetOf<Identifier>()
}

/** A single selection grammar for both rules and actions; tap edits normally, long press selects. */
internal class BatchEditor(
    private val binding: IncludeBatchEditorBinding,
    private val state: BatchSelection,
    private val listActions: EditorListActions,
    private val copy: (Set<Identifier>) -> Unit,
    private val delete: (Set<Identifier>) -> Unit,
    private val move: (Set<Identifier>, Int) -> Unit,
    private val undo: () -> Boolean,
    private val changed: () -> Unit,
) {
    private var items: List<Pair<Identifier, String>> = emptyList()
    private var canUndo = false
    val active get() = state.active
    fun selected(id: Identifier) = if (active) id in state.ids else null
    init {
        binding.batchStart.setOnClickListener { state.active = true; render(); changed() }
        binding.batchClose.setOnClickListener { exit() }
        binding.batchAll.setOnClickListener {
            if (state.ids.size == items.size) state.ids.clear() else state.ids.addAll(items.map { it.first })
            render(); changed()
        }
        binding.batchCopy.setOnClickListener {
            val ids = existing(state.ids)
            if (ids.isNotEmpty()) { copy(ids); exit(); feedback(R.string.productivity_copied, ids.size) }
        }
        binding.batchDelete.setOnClickListener {
            val ids = existing(state.ids)
            if (ids.isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(binding.root.context).setTitle(R.string.productivity_batch_delete)
                .setMessage(binding.root.context.getString(R.string.productivity_delete_count, ids.size))
                .setPositiveButton(R.string.delete_list_item) { _, _ ->
                    val current = existing(ids)
                    if(current.isNotEmpty()) { delete(current); exit(); feedback(R.string.productivity_deleted,current.size) }
                }
                .setNegativeButton(android.R.string.cancel, null).create().showAsOverlay()
        }
        binding.batchMove.setOnClickListener {
            val ids = existing(state.ids)
            if (ids.isEmpty()) return@setOnClickListener
            val remaining = items.filterNot { it.first in ids }
            val choices = remaining.map { item -> binding.root.context.getString(R.string.productivity_move_before, items.indexOf(item) + 1, item.second) } + binding.root.context.getString(R.string.productivity_move_end)
            MaterialAlertDialogBuilder(binding.root.context).setTitle(R.string.productivity_batch_move)
                .setItems(choices.toTypedArray()) { _, index ->
                    // Resolve the chosen boundary again if the draft changed while the picker was open.
                    val current = items.filterNot { it.first in ids }
                    val destination = remaining.getOrNull(index)?.first?.let { id -> current.indexOfFirst { it.first == id }.takeIf { it >= 0 } }
                        ?: if (index == remaining.size) current.size else return@setItems
                    move(ids, destination); exit(); feedback(R.string.productivity_moved,existing(ids).size)
                }.setNegativeButton(android.R.string.cancel, null).create().showAsOverlay()
        }
        binding.batchUndo.setOnClickListener {
            if (undo()) { exit(); Toast.makeText(binding.root.context, R.string.productivity_undone, Toast.LENGTH_SHORT).show() }
        }
        binding.batchUndo.setOnLongClickListener {
            MaterialAlertDialogBuilder(binding.root.context).setMessage(R.string.productivity_draft_only)
                .setPositiveButton(android.R.string.ok, null).create().showAsOverlay(); true
        }
        listOf(binding.batchAll, binding.batchClose, binding.batchCopy, binding.batchMove, binding.batchDelete, binding.batchUndo).forEach {
            TooltipCompat.setTooltipText(it, it.contentDescription)
        }
        listActions.onSelectionBack = ::exit
        render()
    }
    private fun existing(ids: Set<Identifier>) = ids.intersect(items.map { it.first }.toSet())
    private fun feedback(@androidx.annotation.StringRes message: Int, count: Int) {
        Toast.makeText(binding.root.context, binding.root.context.getString(message,count),Toast.LENGTH_SHORT).show()
    }
    fun update(items: List<Pair<Identifier, String>>) {
        this.items = items
        val removed = state.ids.retainAll(items.map { it.first }.toSet())
        if (items.isEmpty()) state.active = false
        render(); if (removed) changed()
    }
    fun undoAvailable(value: Boolean) { canUndo = value; render() }
    fun toggle(id: Identifier) {
        if (items.none { it.first == id }) return
        state.active = true
        if (!state.ids.add(id)) state.ids.remove(id)
        render(); changed()
    }
    fun exit(): Boolean {
        if (!active) return false
        state.active = false; state.ids.clear(); render(); changed(); return true
    }
    private fun render() {
        binding.batchNormal.isVisible = !active
        binding.batchStart.isEnabled = items.isNotEmpty()
        binding.batchSelection.isVisible = active
        binding.batchCount.text = binding.root.context.getString(com.xm.zidonghua.core.ui.R.string.editor_selection_count, state.ids.size, items.size)
        val allSelected = items.isNotEmpty() && state.ids.size == items.size
        binding.batchAll.setText(if (allSelected) com.xm.zidonghua.core.ui.R.string.editor_clear_selection else com.xm.zidonghua.core.ui.R.string.editor_select_all)
        binding.batchAll.contentDescription = binding.batchAll.text
        TooltipCompat.setTooltipText(binding.batchAll, binding.batchAll.text)
        // Reserve the longer state name so Select all does not reflow the toolbar
        // when it becomes Deselect all, especially on narrow phones and large text.
        binding.batchAll.minWidth = maxOf(binding.batchAll.minWidth, kotlin.math.ceil(
            binding.batchAll.paint.measureText(binding.root.context.getString(com.xm.zidonghua.core.ui.R.string.editor_clear_selection)) +
                binding.batchAll.compoundPaddingLeft + binding.batchAll.compoundPaddingRight).toInt())
        binding.batchAll.isEnabled = items.isNotEmpty()
        binding.batchUndo.isVisible = canUndo && !active
        binding.batchCopy.isEnabled = state.ids.isNotEmpty()
        binding.batchMove.isEnabled = state.ids.isNotEmpty() && state.ids.size < items.size
        binding.batchDelete.isEnabled = state.ids.isNotEmpty()
        listActions.setSelectionMode(active, binding.root.context.getString(R.string.productivity_exit_selection))
    }
}
