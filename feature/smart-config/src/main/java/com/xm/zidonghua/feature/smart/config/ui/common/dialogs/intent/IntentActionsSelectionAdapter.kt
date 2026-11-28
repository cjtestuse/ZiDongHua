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
package com.xm.zidonghua.feature.smart.config.ui.common.dialogs.intent

import com.xm.zidonghua.feature.smart.config.ui.common.formatters.actionText

import android.view.LayoutInflater
import android.view.ViewGroup

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.feature.smart.config.databinding.ItemIntentActionBinding
import com.xm.zidonghua.feature.smart.config.R

class IntentActionsSelectionAdapter(
    private val onActionCheckClicked: (String, Boolean) -> Unit,
    private val onActionHelpClicked: (ItemAction) -> Unit,
) : ListAdapter<ItemAction, ItemIntentActionViewHolder>(ItemIntentActionDiffUtilCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ItemIntentActionViewHolder =
        ItemIntentActionViewHolder(
            viewBinding = ItemIntentActionBinding.inflate(LayoutInflater.from(parent.context), parent, false),
            onActionCheckClicked = onActionCheckClicked,
            onActionHelpClicked = onActionHelpClicked,
        )

    override fun onBindViewHolder(holder: ItemIntentActionViewHolder, position: Int) {
        holder.onBind(getItem(position))
    }
}

/** DiffUtil Callback comparing two ActionItem when updating the [IntentActionsSelectionAdapter] list. */
object ItemIntentActionDiffUtilCallback: DiffUtil.ItemCallback<ItemAction>() {
    override fun areItemsTheSame(oldItem: ItemAction, newItem: ItemAction): Boolean =
        oldItem.action.value == newItem.action.value
    override fun areContentsTheSame(oldItem: ItemAction, newItem: ItemAction): Boolean =
        oldItem == newItem
}

/**
 * View holder displaying an action in the [IntentActionsSelectionAdapter].
 * @param viewBinding the view binding for this item.
 */
class ItemIntentActionViewHolder(
    private val viewBinding: ItemIntentActionBinding,
    private val onActionCheckClicked: (String, Boolean) -> Unit,
    private val onActionHelpClicked: (ItemAction) -> Unit,
) : RecyclerView.ViewHolder(viewBinding.root) {

    fun onBind(item: ItemAction) {
        viewBinding.apply {
            val text = item.action.actionText()
            val title = text?.let { root.context.getString(it.title) } ?: item.action.displayName
            actionName.text = title
            actionDescription.setText(text?.summary ?: R.string.intent_action_unknown_summary)
            buttonState.isChecked = item.isSelected
            buttonState.contentDescription = title

            btnHelp.contentDescription = root.context.getString(R.string.intent_action_help_button, title)
            btnHelp.setOnClickListener { onActionHelpClicked(item) }
            buttonState.setOnClickListener { onActionCheckClicked(item.action.value, !item.isSelected) }
            root.setOnClickListener { onActionCheckClicked(item.action.value, !item.isSelected) }
        }
    }
}
