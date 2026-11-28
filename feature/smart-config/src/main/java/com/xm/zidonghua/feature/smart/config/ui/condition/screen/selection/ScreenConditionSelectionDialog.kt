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
package com.xm.zidonghua.feature.smart.config.ui.condition.screen.selection

import com.xm.zidonghua.core.ui.bindings.dialogs.setBackNavigation

import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.ui.bindings.lists.setEmptyText
import com.xm.zidonghua.core.ui.bindings.lists.updateState
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogBaseListBinding
import com.xm.zidonghua.feature.smart.config.databinding.ItemScreenConditionGridBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.bindings.bind
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.UiScreenCondition

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.Job
import kotlin.getValue

class ScreenConditionSelectionDialog(
    private val conditionList: List<UiScreenCondition>,
    private val onConditionSelected: (ScreenCondition) -> Unit,
): OverlayDialog(R.style.ScenarioConfigTheme) {

    /** View model for this content. */
    private val viewModel: ScreenConditionSelectionViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { screenConditionSelectionViewModel() },
    )
    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogBaseListBinding

    /** Adapter for the list of condition. */
    private lateinit var conditionsAdapter: ScreenConditionsAdapter

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogBaseListBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                setBackNavigation()
                dialogTitle.setText(R.string.dialog_title_condition_selection)
                buttonSave.visibility = View.GONE
                buttonDismiss.setDebouncedOnClickListener { back() }
            }
        }

        conditionsAdapter = ScreenConditionsAdapter(
            bitmapProvider = viewModel::getConditionBitmap,
            onConditionSelected = ::onConditionClicked,
        )

        viewBinding.layoutLoadableList.apply {
            setEmptyText(R.string.message_empty_screen_condition_list_title)
            list.apply {
                adapter = conditionsAdapter
                layoutManager = GridLayoutManager(
                    context,
                    2,
                )
            }
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.layoutTopBar.setDraftCompletion()
        viewBinding.layoutLoadableList.updateState(conditionList)
        conditionsAdapter.submitList(conditionList)
    }

    private fun onConditionClicked(condition: ScreenCondition) {
        backAndThen { onConditionSelected(condition) }
    }

}

/**
 * Adapter for the list of condition.
 * @param onConditionSelected listener on user click on a condition.
 */
private class ScreenConditionsAdapter(
    private val bitmapProvider: (ScreenCondition.Image, onBitmapLoaded: (Bitmap?) -> Unit) -> Job?,
    private val onConditionSelected: (ScreenCondition) -> Unit,
) : ListAdapter<UiScreenCondition, ScreenConditionViewHolder>(ScreenConditionsDiffUtilCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ScreenConditionViewHolder =
        ScreenConditionViewHolder(
            ItemScreenConditionGridBinding.inflate(LayoutInflater.from(parent.context), parent, false),
            bitmapProvider,
            onConditionSelected,
        )

    override fun onBindViewHolder(holder: ScreenConditionViewHolder, position: Int) {
        holder.onBind(getItem(position))
    }

    override fun onViewRecycled(holder: ScreenConditionViewHolder) {
        holder.onUnbind()
        super.onViewRecycled(holder)
    }
}

/** DiffUtil Callback comparing two items when updating the [ScreenConditionsAdapter] list. */
private object ScreenConditionsDiffUtilCallback: DiffUtil.ItemCallback<UiScreenCondition>() {
    override fun areItemsTheSame(oldItem: UiScreenCondition, newItem: UiScreenCondition): Boolean =
        oldItem.condition.id == newItem.condition.id
    override fun areContentsTheSame(oldItem: UiScreenCondition, newItem: UiScreenCondition): Boolean =
        oldItem == newItem
}

/**
 * ViewHolder for an Condition.
 *
 * @param viewBinding the view binding for this view holder views.
 * @param bitmapProvider provides the conditions bitmap.
 * @param onConditionSelected called when the user select a condition.
 */
private class ScreenConditionViewHolder(
    val viewBinding: ItemScreenConditionGridBinding,
    private val bitmapProvider: (ScreenCondition.Image, onBitmapLoaded: (Bitmap?) -> Unit) -> Job?,
    private val onConditionSelected: (ScreenCondition) -> Unit,
): RecyclerView.ViewHolder(viewBinding.root) {

    /** Job for the loading of the condition bitmap. Null until bound. */
    private var bitmapLoadingJob: Job? = null

    fun onBind(condition: UiScreenCondition) {
        bitmapLoadingJob?.cancel()
        bitmapLoadingJob = viewBinding.cardImageCondition.bind(
            condition,
            bitmapProvider,
            onConditionSelected,
        )
    }

    /** Unbind this view holder for a previously bound data model. */
    fun onUnbind() {
        bitmapLoadingJob?.cancel()
        bitmapLoadingJob = null
    }
}
