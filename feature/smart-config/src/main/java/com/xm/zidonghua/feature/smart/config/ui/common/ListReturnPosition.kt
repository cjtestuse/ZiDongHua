package com.xm.zidonghua.feature.smart.config.ui.common

import android.os.Parcelable
import androidx.recyclerview.widget.RecyclerView
import com.xm.zidonghua.core.base.identifier.Identifier

/** Keep the viewport; reveal the edited/new row only when it is outside it. */
internal class ListReturnPosition {
    private var previous: List<Identifier>? = null
    private var target: Identifier? = null
    private var saved: Parcelable? = null
    fun edit(id: Identifier) { target = id }
    fun save(list: RecyclerView) { saved = list.layoutManager?.onSaveInstanceState() }
    fun submitted(list: RecyclerView, ids: List<Identifier>) {
        saved?.let { list.layoutManager?.onRestoreInstanceState(it); saved = null }
        val added = previous?.let { before -> ids.firstOrNull { it !in before } }
        val selected = target?.takeIf { it in ids } ?: added
        previous = ids.toList(); target = null
        val index = ids.indexOf(selected)
        if (index < 0) return
        list.post {
            if (list.findViewHolderForAdapterPosition(index) == null) list.scrollToPosition(index)
            list.post {
                list.findViewHolderForAdapterPosition(index)?.itemView?.let {
                    it.animate().cancel(); it.alpha = 0.6f; it.animate().alpha(1f).setDuration(180).start()
                    it.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
                }
            }
        }
    }
}
