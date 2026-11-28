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

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.xm.zidonghua.core.ui.menus.OverflowMenuAction
import com.xm.zidonghua.core.ui.menus.showOverflowMenu
import androidx.recyclerview.widget.RecyclerView
import com.xm.zidonghua.R
import com.xm.zidonghua.databinding.ItemEmptyScenarioBinding
import com.xm.zidonghua.databinding.ItemScenarioGroupHeaderBinding
import com.xm.zidonghua.databinding.ItemSmartScenarioBinding
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.google.android.material.color.MaterialColors

class GroupHeaderViewHolder(private val viewBinding: ItemScenarioGroupHeaderBinding) : RecyclerView.ViewHolder(viewBinding.root) {
    fun onBind(item: ScenarioListUiState.Item.GroupHeader) { viewBinding.groupTitle.text = item.title }
}

class EmptyScenarioHolder(
    private val viewBinding: ItemEmptyScenarioBinding,
    private val configureScenarioListener: (ScenarioListUiState.Item.ScenarioItem.Empty) -> Unit,
    private val groupActionListener: (ScenarioListUiState.Item.ScenarioItem.Empty) -> Unit,
    private val deleteScenarioListener: (ScenarioListUiState.Item.ScenarioItem.Empty) -> Unit,
    private val exportClickedListener: (ScenarioListUiState.Item.ScenarioItem.Empty) -> Unit,
    private val runResultListener: (ScenarioListUiState.Item.ScenarioItem) -> Unit = {},
) : RecyclerView.ViewHolder(viewBinding.root) {
    fun onBind(item: ScenarioListUiState.Item.ScenarioItem.Empty) = bindScenarioCard(viewBinding.root, item,
        { configureScenarioListener(item) }, { groupActionListener(item) }, null, { deleteScenarioListener(item) }, { exportClickedListener(item) }, { runResultListener(item) })
}

class SmartScenarioViewHolder(
    private val viewBinding: ItemSmartScenarioBinding,
    private val configureScenarioListener: (ScenarioListUiState.Item.ScenarioItem.Valid) -> Unit,
    private val groupActionListener: (ScenarioListUiState.Item.ScenarioItem.Valid) -> Unit,
    private val copyClickedListener: (ScenarioListUiState.Item.ScenarioItem.Valid) -> Unit,
    private val deleteScenarioListener: (ScenarioListUiState.Item.ScenarioItem.Valid) -> Unit,
    private val exportClickedListener: (ScenarioListUiState.Item.ScenarioItem.Valid) -> Unit,
    private val runResultListener: (ScenarioListUiState.Item.ScenarioItem) -> Unit = {},
) : RecyclerView.ViewHolder(viewBinding.root) {
    fun onBind(item: ScenarioListUiState.Item.ScenarioItem.Valid.Scene) = bindScenarioCard(viewBinding.root, item,
        { configureScenarioListener(item) }, { groupActionListener(item) }, { copyClickedListener(item) }, { deleteScenarioListener(item) }, { exportClickedListener(item) }, { runResultListener(item) })
}

private fun bindScenarioCard(
    root: View,
    item: ScenarioListUiState.Item.ScenarioItem,
    configure: () -> Unit,
    edit: () -> Unit,
    copy: (() -> Unit)?,
    delete: () -> Unit,
    export: () -> Unit,
    result: () -> Unit,
) {
    val context = root.context
    root.findViewById<TextView>(R.id.scenario_name).text = item.displayName
    root.findViewById<TextView>(R.id.scenario_summary).text = when (item) {
        is ScenarioListUiState.Item.ScenarioItem.Valid.Scene -> context.getString(R.string.product_rules_summary, item.summary.eventCount)
        is ScenarioListUiState.Item.ScenarioItem.Empty -> context.getString(R.string.product_scenario_empty,
            context.getString(R.string.item_title_smart_scenario))
    }
    root.findViewById<TextView>(R.id.scenario_hint)?.setText(
        R.string.journey_empty_smart_hint)
    root.findViewById<ImageView>(R.id.scenario_icon).apply {
        setImageResource(item.iconRes)
        imageTintList = ColorStateList.valueOf(MaterialColors.getColor(this,
            androidx.appcompat.R.attr.colorPrimary))
        backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(this,
            com.google.android.material.R.attr.colorPrimaryContainer))
    }
    root.setOnClickListener { configure() }
    root.setOnLongClickListener { edit(); true }
    root.findViewById<View>(R.id.button_more).setOnClickListener { anchor ->
        anchor.showOverflowMenu(buildList {
            add(OverflowMenuAction(R.string.product_edit_info, onClick = edit))
            if (copy != null) add(OverflowMenuAction(R.string.product_copy, onClick = copy))
            add(OverflowMenuAction(com.xm.zidonghua.feature.smart.config.R.string.productivity_run_title, onClick = result))
            add(OverflowMenuAction(R.string.product_export, onClick = export))
            add(OverflowMenuAction(R.string.product_delete, destructive = true, onClick = delete))
        })
    }
}
