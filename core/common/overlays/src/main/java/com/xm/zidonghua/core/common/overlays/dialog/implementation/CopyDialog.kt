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
package com.xm.zidonghua.core.common.overlays.dialog.implementation

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.annotation.StyleRes
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

import com.xm.zidonghua.core.common.overlays.databinding.DialogBaseCopyBinding
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.ui.bindings.lists.setEmptyText
import com.xm.zidonghua.core.ui.bindings.lists.updateState
import com.xm.zidonghua.core.ui.bindings.dialogs.setOnDismissClickedListener
import com.xm.zidonghua.core.ui.bindings.dialogs.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.dialogs.setup
import com.xm.zidonghua.core.ui.bindings.dialogs.setActionLabel

abstract class CopyDialog(
    @StyleRes theme: Int,
) : OverlayDialog(theme) {

    /** ViewBinding containing the views for this dialog. */
    protected lateinit var viewBinding: DialogBaseCopyBinding
    /** The resource id for the dialog title. */
    protected abstract val titleRes: Int
    /** The resource id for the search hint text. */
    protected abstract val searchHintRes: Int
    /** The resource id for the text displayed when there is nothing to copy. */
    protected abstract val emptyRes: Int
    private var searching = false
    private var searchQuery: String? = null
    private var searchVersion = 0

    final override fun onCreateView(): ViewGroup {
        viewBinding = DialogBaseCopyBinding.inflate(LayoutInflater.from(context))
        viewBinding.apply {
            layoutTopBar.apply {
                setup(titleRes, searchHintRes) { active ->
                    searching = active
                    updateCopySearch(if (active) searchEdit.text.toString() else null)
                }
                setOnDismissClickedListener { debounceUserInteraction { back() } }
                setOnTextChangedListener { if (searching) updateCopySearch(it) }
                buttonCopy.setOnClickListener { if (it.isEnabled) onCopyClicked() }
            }

            layoutLoadableList.setEmptyText(emptyRes)
            // Filtering replaces sections; insertion/move animations make restored rows jump.
            layoutLoadableList.list.itemAnimator = null
        }

        setCopySelectionCount(0)
        return viewBinding.root
    }

    protected fun setCopySelectionCount(count: Int) {
        val visibleCount = if (searching && viewBinding.layoutTopBar.searchEdit.text.isNullOrBlank()) 0 else count
        viewBinding.layoutTopBar.buttonCopy.apply {
            isEnabled = visibleCount > 0
            setActionLabel(if (visibleCount > 0) context.getString(com.xm.zidonghua.core.ui.R.string.copy_selected_count, visibleCount)
                else context.getString(com.xm.zidonghua.core.ui.R.string.copy_selected))
        }
    }

    private fun updateCopySearch(query: String?) {
        // null means browsing; an empty query means searching without input yet.
        val normalized = query?.trim()
        // Normalizing spaces can leave the model unchanged, with no new list emission.
        if (searchQuery == normalized) return
        searchQuery = normalized
        searchVersion++
        // Keep the viewport measured. Reveal it only after the replacement list commits.
        viewBinding.layoutLoadableList.root.visibility = View.INVISIBLE
        setCopySelectionCount(0)
        onSearchQueryChanged(normalized)
    }

    protected fun <T : Any, H : RecyclerView.ViewHolder> submitCopyList(
        adapter: ListAdapter<T, H>,
        items: List<T>?,
        selectedCount: Int,
        query: String?,
    ) {
        if (query != searchQuery) return
        val version = searchVersion
        adapter.submitList(items) {
            if (version != searchVersion) return@submitList
            viewBinding.layoutLoadableList.updateState(items)
            viewBinding.layoutLoadableList.root.visibility =
                if (searchQuery?.isBlank() == true) View.INVISIBLE else View.VISIBLE
            setCopySelectionCount(selectedCount)
        }
    }

    abstract fun onSearchQueryChanged(newText: String?)
    abstract fun onCopyClicked()
}
