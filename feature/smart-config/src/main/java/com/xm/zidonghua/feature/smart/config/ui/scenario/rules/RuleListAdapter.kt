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

import android.view.View
import android.view.LayoutInflater
import android.view.ViewGroup

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.databinding.ItemScreenEventBinding
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.bind
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.UiRule

import java.util.Collections

/**
 * Adapter displaying a list of events.
 *
 * @param itemClickedListener listener called when the user clicks on an item.
 * @param itemReorderListener listener called when the user finish moving an item.
 * @param itemViewBound listener called when a view is bound to an Event item.
 */
class RuleListAdapter(
    private val itemClickedListener: (RuleEvent) -> Unit,
    private val itemReorderListener: (List<UiRule>) -> Unit,
    private val onMore: (RuleEvent, View) -> Unit,
    private val selection: (com.xm.zidonghua.core.base.identifier.Identifier) -> Boolean?,
    private val onSelect: (com.xm.zidonghua.core.base.identifier.Identifier) -> Unit,
    private val onDrag: (RecyclerView.ViewHolder) -> Unit,
) : ListAdapter<UiRule, ImageEventViewHolder>(ImageEventDiffUtilCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ImageEventViewHolder =
        ItemScreenEventBinding.inflate(LayoutInflater.from(parent.context), parent, false).let { binding ->
            ImageEventViewHolder(binding)
        }

    override fun onBindViewHolder(holder: ImageEventViewHolder, position: Int) {
        holder.bindEvent(getItem(position), position, itemClickedListener, onMore, selection(getItem(position).event.id), onSelect, onDrag)
    }

    override fun onCurrentListChanged(previousList: MutableList<UiRule>, currentList: MutableList<UiRule>) {
        super.onCurrentListChanged(previousList, currentList)
        // A moved item's contents may be identical while its displayed ordinal has changed.
        notifyItemRangeChanged(0, currentList.size, ORDER_CHANGED)
    }

    override fun onBindViewHolder(holder: ImageEventViewHolder, position: Int, payloads: MutableList<Any>) {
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
    fun moveEvents(from: Int, to: Int) {
        val newList = currentList.toMutableList()
        Collections.swap(newList, from, to)
        submitList(newList)
    }

    /** Notify for an item drag and drop completion. */
    fun notifyMoveFinished() {
        itemReorderListener(currentList)
    }
}

/** DiffUtil Callback comparing two ActionItem when updating the [RuleListAdapter] list. */
object ImageEventDiffUtilCallback: DiffUtil.ItemCallback<UiRule>() {
    override fun areItemsTheSame(oldItem: UiRule, newItem: UiRule): Boolean =
        oldItem.event.id == newItem.event.id

    override fun areContentsTheSame(oldItem: UiRule, newItem: UiRule): Boolean =
        oldItem == newItem
}

/**
 * View holder displaying a click in the [RuleListAdapter].
 * @param holderViewBinding the view binding for this item.
 */
class ImageEventViewHolder internal constructor(private val holderViewBinding: ItemScreenEventBinding) : RecyclerView.ViewHolder(holderViewBinding.root) {

    /**
     * Bind this view holder to an event.
     *
     * @param item the item providing the binding data.
     * @param itemClickedListener listener called when an event is clicked.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    fun bindEvent(item: UiRule, index: Int, itemClickedListener: (RuleEvent) -> Unit, onMore: (RuleEvent, View) -> Unit,
        selected: Boolean?, onSelect: (com.xm.zidonghua.core.base.identifier.Identifier) -> Unit, onDrag: (RecyclerView.ViewHolder) -> Unit) {
        holderViewBinding.bind(item = item, startBtnVisible = true, selected = selected,
            itemClickedListener = itemClickedListener, itemCheckboxClicked = { onSelect(it.id) })
        holderViewBinding.checkboxCopy.contentDescription = item.name
        holderViewBinding.root.setOnLongClickListener { onSelect(item.event.id); true }
        holderViewBinding.btnStart.visibility = if (selected == null) View.VISIBLE else View.INVISIBLE
        holderViewBinding.btnStart.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && selected == null) onDrag(this)
            false
        }
        bindOrder(item, index)
        holderViewBinding.buttonMore.visibility = if (selected == null) View.VISIBLE else View.GONE
        holderViewBinding.buttonMore.setOnClickListener { onMore(item.event, it) }
    }
    fun bindOrder(item: UiRule, index: Int) {
        holderViewBinding.textName.text = itemView.context.getString(com.xm.zidonghua.feature.smart.config.R.string.ordered_list_name, index + 1, item.name)
    }
}

/** ItemTouchHelper attached to the adapter in order for the user to change the order of the events. */
class ImageEventReorderTouchHelper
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

        (recyclerView.adapter as RuleListAdapter).moveEvents(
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
            (recyclerView.adapter as RuleListAdapter).notifyMoveFinished()
            isDragging = false
        }
    }
}
