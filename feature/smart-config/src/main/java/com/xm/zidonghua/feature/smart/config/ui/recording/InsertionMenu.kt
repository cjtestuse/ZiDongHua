package com.xm.zidonghua.feature.smart.config.ui.recording

import android.view.View
import com.xm.zidonghua.core.ui.menus.OverflowMenuAction
import com.xm.zidonghua.core.ui.menus.showOverflowMenu
import com.xm.zidonghua.feature.smart.config.R

/** Resolve the item's current position on selection, including after reorder or list refresh. */
internal fun View.showInsertionMenu(
    currentIndex: () -> Int?,
    insert: (index: Int, record: Boolean) -> Unit,
    remove: () -> Unit,
    copyAndEdit: (() -> Unit)? = null,
) = showOverflowMenu(insertionMenuActions(currentIndex, insert, remove, copyAndEdit,
    com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)))

internal fun insertionMenuActions(currentIndex: () -> Int?, insert: (Int, Boolean) -> Unit,
    remove: () -> Unit, copyAndEdit: (() -> Unit)? = null, recordingEnabled: Boolean = true): List<OverflowMenuAction> {
    fun select(after: Boolean, record: Boolean) {
        currentIndex()?.takeIf { it >= 0 }?.let { insert(it + if (after) 1 else 0, record) }
    }
    return buildList {
        addAll(listOf(
        OverflowMenuAction(R.string.insert_before, icon = R.drawable.ic_add) { select(false, false) },
        OverflowMenuAction(R.string.insert_after, icon = R.drawable.ic_add) { select(true, false) },
        ))
        if (recordingEnabled) {
            add(OverflowMenuAction(R.string.record_before, icon = R.drawable.ic_recording) { select(false, true) })
            add(OverflowMenuAction(R.string.record_after, icon = R.drawable.ic_recording) { select(true, true) })
        }
        if (copyAndEdit != null) add(OverflowMenuAction(R.string.config_copy_edit, icon = R.drawable.ic_copy) {
            if (currentIndex()?.takeIf { it >= 0 } != null) copyAndEdit()
        })
        add(OverflowMenuAction(R.string.delete_list_item, icon = R.drawable.ic_delete, destructive = true) {
            if (currentIndex()?.takeIf { it >= 0 } != null) remove()
        })
    }
}
