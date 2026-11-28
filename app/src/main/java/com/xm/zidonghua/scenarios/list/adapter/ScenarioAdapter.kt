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
package com.xm.zidonghua.scenarios.list.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.R
import com.xm.zidonghua.databinding.ItemEmptyScenarioBinding
import com.xm.zidonghua.databinding.ItemScenarioGroupHeaderBinding
import com.xm.zidonghua.databinding.ItemSmartScenarioBinding
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState

/**
 * Adapter for the display of the click scenarios created by the user into a RecyclerView.
 *
 * @param configureScenarioListener listener upon the click on a scenario.
 * @param groupActionListener listener upon the group action of a scenario.
 * @param deleteScenarioListener listener upon the delete button of a scenario.
 */
class ScenarioAdapter(
    private val groupActionListener: ((ScenarioListUiState.Item.ScenarioItem) -> Unit),
    private val copyClickedListener: ((ScenarioListUiState.Item.ScenarioItem.Valid) -> Unit),
    private val deleteScenarioListener: ((ScenarioListUiState.Item.ScenarioItem) -> Unit),
    private val configureScenarioListener: (ScenarioListUiState.Item.ScenarioItem) -> Unit,
    private val exportClickedListener: (ScenarioListUiState.Item.ScenarioItem) -> Unit,
    private val runResultListener: (ScenarioListUiState.Item.ScenarioItem) -> Unit = {},
) : ListAdapter<ScenarioListUiState.Item, RecyclerView.ViewHolder>(ScenarioDiffUtilCallback) {

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is ScenarioListUiState.Item.GroupHeader -> R.layout.item_scenario_group_header
            is ScenarioListUiState.Item.ScenarioItem.Empty -> R.layout.item_empty_scenario
            is ScenarioListUiState.Item.ScenarioItem.Valid.Scene -> R.layout.item_smart_scenario
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        when (viewType) {
            R.layout.item_scenario_group_header -> GroupHeaderViewHolder(
                viewBinding = ItemScenarioGroupHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false),
            )

            R.layout.item_empty_scenario -> EmptyScenarioHolder(
                viewBinding = ItemEmptyScenarioBinding.inflate(LayoutInflater.from(parent.context), parent, false),
                groupActionListener = groupActionListener,
                deleteScenarioListener = deleteScenarioListener,
                configureScenarioListener = configureScenarioListener,
                exportClickedListener = exportClickedListener,
                runResultListener = runResultListener,
            )

            R.layout.item_smart_scenario -> SmartScenarioViewHolder(
                viewBinding = ItemSmartScenarioBinding.inflate(LayoutInflater.from(parent.context), parent, false),
                groupActionListener = groupActionListener,
                copyClickedListener = copyClickedListener,
                deleteScenarioListener = deleteScenarioListener,
                configureScenarioListener = configureScenarioListener,
                exportClickedListener = exportClickedListener,
                runResultListener = runResultListener,
            )

            else -> throw IllegalArgumentException("Unsupported view type !")
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is GroupHeaderViewHolder -> holder.onBind(getItem(position) as ScenarioListUiState.Item.GroupHeader)
            is EmptyScenarioHolder -> holder.onBind(getItem(position) as ScenarioListUiState.Item.ScenarioItem.Empty)
            is SmartScenarioViewHolder -> holder.onBind(getItem(position) as ScenarioListUiState.Item.ScenarioItem.Valid.Scene)
        }
    }
}

/** DiffUtil Callback comparing two ScenarioItem when updating the [ScenarioAdapter] list. */
object ScenarioDiffUtilCallback: DiffUtil.ItemCallback<ScenarioListUiState.Item>() {
    override fun areItemsTheSame(oldItem: ScenarioListUiState.Item, newItem: ScenarioListUiState.Item): Boolean =
        when {
            oldItem is ScenarioListUiState.Item.GroupHeader && newItem is ScenarioListUiState.Item.GroupHeader ->
                oldItem.groupName == newItem.groupName
            oldItem is ScenarioListUiState.Item.ScenarioItem.Empty.Scene && newItem is ScenarioListUiState.Item.ScenarioItem.Empty.Scene ->
                oldItem.scenarioId == newItem.scenarioId
            oldItem is ScenarioListUiState.Item.ScenarioItem.Valid.Scene && newItem is ScenarioListUiState.Item.ScenarioItem.Valid.Scene ->
                oldItem.scenarioId == newItem.scenarioId
            else -> false
        }

    override fun areContentsTheSame(oldItem: ScenarioListUiState.Item, newItem: ScenarioListUiState.Item): Boolean =
        oldItem == newItem
}
