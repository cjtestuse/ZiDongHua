package com.xm.zidonghua.core.ui.bindings.buttons

import android.view.View
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import com.xm.zidonghua.core.ui.databinding.IncludeFloatingActionButtonsBinding
import com.xm.zidonghua.core.ui.bindings.lists.reserveFloatingActionsSpace

/** Common list editing actions: create/record at the thumb, copy/clear/save directly in the header. */
class EditorListActions(
    private val header: IncludeDialogNavigationTopBarBinding,
    private val creation: IncludeFloatingActionButtonsBinding,
) {
    var onSelectionBack: (() -> Boolean)? = null
    fun consumeSelectionBack(): Boolean = onSelectionBack?.invoke() == true
    private var normalBackDescription: CharSequence? = null
    fun setSelectionMode(active: Boolean, selectionBackDescription: CharSequence? = null) {
        if (active) {
            if (normalBackDescription == null) normalBackDescription = header.buttonDismiss.contentDescription
            if (selectionBackDescription != null) header.buttonDismiss.contentDescription = selectionBackDescription
        } else {
            normalBackDescription?.let { header.buttonDismiss.contentDescription = it }
            normalBackDescription = null
        }
        TooltipCompat.setTooltipText(header.buttonDismiss, header.buttonDismiss.contentDescription)
        creation.root.isVisible = !active
        header.buttonCopy.isVisible = !active && copy != null
        header.buttonDelete.isVisible = !active && clear != null
        header.buttonSave.isVisible = !active
    }
    private var copy: QuickAction? = null
    private var clear: QuickAction? = null
    var copyEnabled = false
        set(value) { field = value; header.buttonCopy.isEnabled = copy != null && value }
    var clearEnabled = false
        set(value) { field = value; header.buttonDelete.isEnabled = clear != null && value }
    var saveEnabled: Boolean
        get() = header.buttonSave.isEnabled
        set(value) { header.buttonSave.isEnabled = value }
    val createButton get() = creation.primary
    val recordButton get() = creation.buttonRecord
    private var saveLabel: CharSequence? = null

    fun show(create: QuickAction, copy: QuickAction? = null, record: QuickAction? = null,
        clear: QuickAction? = null, save: QuickAction? = null) {
        this.copy = copy; this.clear = clear
        copyEnabled = copy?.enabled == true; clearEnabled = clear?.enabled == true
        creation.setActions(create, record)
        creation.root.isVisible = true
        // A tabbed dialog owns its Save listener for its entire lifetime. A page may
        // configure list actions without replacing it with a stopped page's callback.
        if (save != null) header.buttonSave.apply {
            isVisible = true; isEnabled = save.enabled
            contentDescription = context.getString(save.label)
            saveLabel = contentDescription
            TooltipCompat.setTooltipText(this, contentDescription)
            setOnClickListener { if (isEnabled && creation.root.isEnabled) save.onClick() }
        }
        if (save != null) header.buttonSave.text = header.root.context.getString(save.label)
        header.buttonCopy.bind(copy) { copyEnabled }
        header.buttonDelete.bind(clear) { clearEnabled }
    }

    fun reserveListSpace(list: RecyclerView) { list.reserveFloatingActionsSpace(creation.root, inlineActions = true) }

    private fun View.bind(action: QuickAction?, enabled: () -> Boolean) {
        isVisible = action != null
        isEnabled = action != null && enabled()
        if (action == null) {
            setOnClickListener(null)
            TooltipCompat.setTooltipText(this, null)
            return
        }
        contentDescription = context.getString(action.label)
        TooltipCompat.setTooltipText(this, contentDescription)
        setOnClickListener { if (isEnabled && enabled() && creation.root.isEnabled) action.onClick() }
    }

    fun hide() {
        onSelectionBack = null
        creation.root.isVisible = false
        copy = null; clear = null
        header.buttonCopy.bind(null) { false }
        header.buttonDelete.bind(null) { false }
    }

    fun setSaving(saving: Boolean) {
        header.saveProgress.isVisible = saving
        if (saving) header.buttonSave.icon = null else header.buttonSave.setIconResource(R.drawable.ic_confirm)
        header.buttonSave.contentDescription = if (saving) header.root.context.getString(R.string.editor_saving)
            else saveLabel ?: header.root.context.getString(R.string.product_ui_save)
        TooltipCompat.setTooltipText(header.buttonSave, header.buttonSave.contentDescription)
    }
}
