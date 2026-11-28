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
package com.xm.zidonghua.feature.smart.config.ui.action.scene

import com.xm.zidonghua.core.ui.bindings.dialogs.setBackNavigation

import android.view.LayoutInflater
import android.view.ViewGroup

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.core.ui.bindings.lists.setEmptyText
import com.xm.zidonghua.core.ui.bindings.lists.updateState
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogBaseListBinding
import com.xm.zidonghua.feature.smart.config.databinding.ItemCounterNameBinding
import com.google.android.material.bottomsheet.BottomSheetDialog

class SceneSelectionDialog(
    private val items: List<AvailableScene>,
    private val onSceneSelected: (AvailableScene) -> Unit,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    private lateinit var viewBinding: DialogBaseListBinding
    private lateinit var adapter: SceneSelectionAdapter

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogBaseListBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                setBackNavigation()
                dialogTitle.setText(R.string.field_run_scene_scenario_title)
                buttonDismiss.setDebouncedOnClickListener { back() }
            }

            adapter = SceneSelectionAdapter { item ->
                debounceUserInteraction {
                    backAndThen { onSceneSelected(item) }
                }
            }

            layoutLoadableList.apply {
                setEmptyText(
                    R.string.message_empty_scene_list_title,
                    R.string.message_empty_scene_list_desc,
                )
                list.adapter = adapter
                list.addItemDecoration(DividerItemDecoration(context, DividerItemDecoration.VERTICAL))
            }
        }

        return viewBinding.root
    }

    override fun onStart() {
        super.onStart()
        viewBinding.layoutLoadableList.updateState(items)
        adapter.submitList(items)
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) = Unit
}

private class SceneSelectionAdapter(
    private val onItemSelected: (AvailableScene) -> Unit,
) : ListAdapter<AvailableScene, SceneViewHolder>(SceneDiffUtilCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SceneViewHolder =
        SceneViewHolder(
            ItemCounterNameBinding.inflate(LayoutInflater.from(parent.context), parent, false),
            onItemSelected,
        )

    override fun onBindViewHolder(holder: SceneViewHolder, position: Int) {
        holder.onBind(getItem(position))
    }
}

private object SceneDiffUtilCallback : DiffUtil.ItemCallback<AvailableScene>() {
    override fun areItemsTheSame(oldItem: AvailableScene, newItem: AvailableScene): Boolean =
        oldItem.id == newItem.id

    override fun areContentsTheSame(oldItem: AvailableScene, newItem: AvailableScene): Boolean =
        oldItem == newItem
}

private class SceneViewHolder(
    private val viewBinding: ItemCounterNameBinding,
    private val onItemSelected: (AvailableScene) -> Unit,
) : RecyclerView.ViewHolder(viewBinding.root) {

    fun onBind(item: AvailableScene) {
        viewBinding.title.text = item.name
        viewBinding.description.visibility = android.view.View.GONE
        viewBinding.root.setOnClickListener { onItemSelected(item) }
    }
}
