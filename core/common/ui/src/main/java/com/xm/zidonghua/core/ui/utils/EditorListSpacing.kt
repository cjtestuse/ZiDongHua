package com.xm.zidonghua.core.ui.utils

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView

/** Shared margins for draggable rule and action cards; scrolling and ordering stay unchanged. */
class EditorListSpacing(context: Context, private val excludedViewTypes: Set<Int> = emptySet()) : RecyclerView.ItemDecoration() {
    private val horizontal = context.resources.getDimensionPixelSize(com.xm.zidonghua.core.ui.R.dimen.editor_list_horizontal_inset)
    private val vertical = context.resources.getDimensionPixelSize(com.xm.zidonghua.core.ui.R.dimen.editor_list_vertical_inset)
    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        // During a list replacement the adapter position can be NO_POSITION. The bound
        // holder still has the correct type, so headers must not acquire card margins.
        if (parent.getChildViewHolder(view)?.itemViewType in excludedViewTypes) {
            outRect.setEmpty()
            return
        }
        outRect.set(horizontal, vertical, horizontal, vertical)
    }
}
