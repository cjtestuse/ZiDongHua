/*
 * Copyright (C) 2026 Kevin Buzeau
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
package com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.alphabet

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding

import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.ItemAlphabetBinding
import com.xm.zidonghua.feature.smart.config.databinding.ItemMessageHeaderBinding

class AlphabetModelItemAdapter(
    private val onItemClicked: (item: AlphabetSelectionItem) -> Unit,
) : ListAdapter<AlphabetSelectionItem, AlphabetSelectionViewHolder>(AlphabetItemDiffUtilCallback) {

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is AlphabetSelectionItem.Header -> R.layout.item_message_header
            is AlphabetSelectionItem.Alphabet -> R.layout.item_alphabet
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AlphabetSelectionViewHolder =
            when (viewType) {
                    R.layout.item_message_header -> AlphabetSelectionViewHolder.Header(
                        ItemMessageHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false),
                        )

                    R.layout.item_alphabet -> AlphabetSelectionViewHolder.Item(
                        ItemAlphabetBinding.inflate(LayoutInflater.from(parent.context), parent, false),
                            onItemClicked,
                        )

                    else -> throw IllegalArgumentException("Unsupported item type")
                }


       override fun onBindViewHolder(holder: AlphabetSelectionViewHolder, position: Int) =
           when (holder) {
               is AlphabetSelectionViewHolder.Header ->
                   holder.onBind((getItem(position) as AlphabetSelectionItem.Header))
               is AlphabetSelectionViewHolder.Item ->
                   holder.onBind((getItem(position) as AlphabetSelectionItem.Alphabet))
           }
    }

sealed class AlphabetSelectionViewHolder(viewBinding: ViewBinding) : RecyclerView.ViewHolder(viewBinding.root) {

    internal class Header (
        val viewBinding: ItemMessageHeaderBinding,
    ): AlphabetSelectionViewHolder(viewBinding) {

        fun onBind(header: AlphabetSelectionItem.Header) {
            viewBinding.headerText.setText(header.text)
        }
    }

    internal class Item (
        val viewBinding: ItemAlphabetBinding,
        val onItemClicked: (AlphabetSelectionItem) -> Unit,
    ): AlphabetSelectionViewHolder(viewBinding) {

        fun onBind(item: AlphabetSelectionItem.Alphabet) {
            viewBinding.apply {
                alphabetName.setText(item.alphabetName)
                alphabetDesc.setText(item.alphabetDesc)
                root.setOnClickListener { onItemClicked(item) }
                buttonEnabledState.setOnClickListener { onItemClicked(item) }
                buttonEnabledState.visibility = if (item.available && item.selectableWhenInstalled) View.VISIBLE else View.GONE
                buttonEnabledState.isChecked = item.selected
                imageInstalled.visibility = if (item.available && !item.selectableWhenInstalled) View.VISIBLE else View.GONE
                textAvailability.visibility = if (item.available) View.GONE else View.VISIBLE
                textAvailability.setText(R.string.offline_model_missing)

            }
        }
    }
}

internal object AlphabetItemDiffUtilCallback: DiffUtil.ItemCallback<AlphabetSelectionItem>() {

    override fun areItemsTheSame(oldItem: AlphabetSelectionItem, newItem: AlphabetSelectionItem): Boolean =
        (oldItem is AlphabetSelectionItem.Header && newItem is AlphabetSelectionItem.Header) ||
                (oldItem is AlphabetSelectionItem.Alphabet && newItem is AlphabetSelectionItem.Alphabet
                        && oldItem.alphabet == newItem.alphabet)

    override fun areContentsTheSame(oldItem: AlphabetSelectionItem, newItem: AlphabetSelectionItem): Boolean =
        oldItem == newItem
}
