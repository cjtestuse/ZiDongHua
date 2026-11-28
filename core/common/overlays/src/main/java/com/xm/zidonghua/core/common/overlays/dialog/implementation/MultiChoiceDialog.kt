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

import com.xm.zidonghua.core.ui.bindings.dialogs.setBackNavigation

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.ViewHolder

import com.xm.zidonghua.core.common.overlays.databinding.DialogBaseMultiChoiceBinding
import com.xm.zidonghua.core.common.overlays.databinding.ItemMultiChoiceBinding
import com.xm.zidonghua.core.common.overlays.databinding.ItemMultiChoiceSmallBinding
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.common.overlays.R

import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * [OverlayDialog] implementation for a dialog displaying a list of choices to the user.
 *
 * @param T the type of choices in the list. Must extends [DialogChoice].
 * @param theme the resource id of the theme to apply.
 * @param dialogTitleText the title of the dialog.
 * @param choices the choices to be displayed.
 * @param onChoiceSelected the callback to be notified upon user choice selection.
 */
open class MultiChoiceDialog<T : DialogChoice>(
    @StyleRes theme: Int,
    @field:StringRes private val dialogTitleText: Int,
    private val choices: List<T>,
    private val onChoiceSelected: (T) -> Unit,
    private val onCanceled: (() -> Unit)? = null,
) : OverlayDialog(theme) {

    /** ViewBinding containing the views for this dialog. */
    protected lateinit var viewBinding: DialogBaseMultiChoiceBinding
    /** The adapter displaying the choices. */
    protected lateinit var adapter: ChoiceAdapter<T>

    private var selected = false
    private var cancelled = false

    protected open fun choicesForDisplay(): List<T> = choices
    protected open fun sectionForChoice(choice: T): Int? = null

    override fun back() {
        if (!selected && !cancelled) { cancelled = true; onCanceled?.invoke() }
        super.back()
    }

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogBaseMultiChoiceBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                setBackNavigation()
                dialogTitle.setText(dialogTitleText)
                buttonDismiss.setDebouncedOnClickListener {
                    back()
                }
            }

            adapter = ChoiceAdapter(
                choices = choicesForDisplay(),
                sectionForChoice = ::sectionForChoice,
                onChoiceSelected = { choice ->
                    debounceUserInteraction {
                        selected = true
                        backAndThen { onChoiceSelected(choice) }
                    }
                },
            )
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.list.adapter = adapter
    }

}

/**
 * Adapter displaying the choices in the dialog.
 *
 * @param T the type of choices in the list.
 * @param choices the choices to be displayed in the list.
 * @param onChoiceSelected called when the user clicks on a choice.
 */
class ChoiceAdapter<T : DialogChoice>(
    private val choices: List<T>,
    sectionForChoice: (T) -> Int? = { null },
    private val onChoiceSelected: (T) -> Unit,
): RecyclerView.Adapter<MultiChoiceViewHolder<T>>() {
    private val rows = buildList<ChoiceRow<T>> {
        var previousSection: Int? = null
        choices.forEach { choice ->
            val section = sectionForChoice(choice)
            if (section != null && section != previousSection) add(ChoiceRow.Section(section))
            add(ChoiceRow.Option(choice))
            previousSection = section
        }
    }
    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int {
        val row = rows[position]
        if (row is ChoiceRow.Section) return R.layout.item_choice_section
        val item = (row as ChoiceRow.Option).choice

        return when {
            item.description == null && item.iconId == null -> R.layout.item_multi_choice_small
            else -> R.layout.item_multi_choice
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MultiChoiceViewHolder<T> =
        when (viewType) {
            R.layout.item_choice_section -> SectionChoiceViewHolder(
                LayoutInflater.from(parent.context).inflate(viewType, parent, false))
            R.layout.item_multi_choice_small ->
                SmallChoiceViewHolder(ItemMultiChoiceSmallBinding.inflate(LayoutInflater.from(parent.context), parent, false))
            R.layout.item_multi_choice ->
                ChoiceViewHolder(ItemMultiChoiceBinding.inflate(LayoutInflater.from(parent.context), parent, false))
            else -> throw IllegalArgumentException("Unsupported view type !")
        }

    override fun onBindViewHolder(holder: MultiChoiceViewHolder<T>, position: Int) {
        when (val row = rows[position]) {
            is ChoiceRow.Section -> (holder.itemView as android.widget.TextView).setText(row.title)
            is ChoiceRow.Option -> holder.onBind(row.choice, onChoiceSelected)
        }
    }

}

private sealed interface ChoiceRow<out T> {
    data class Section(val title: Int) : ChoiceRow<Nothing>
    data class Option<T>(val choice: T) : ChoiceRow<T>
}

private class SectionChoiceViewHolder<T : DialogChoice>(view: View) : MultiChoiceViewHolder<T>(view) {
    override fun onBind(choice: T, onChoiceSelected: (T) -> Unit) = Unit
}

/**
 * Base view holder for a choice.
 * @param itemView the root view of the item.
 */
abstract class MultiChoiceViewHolder<T : DialogChoice>(itemView: View): ViewHolder(itemView) {

    /**
     * Binds a choice to this view holder.
     * @param choice the choice object to be bound.
     * @param onChoiceSelected listener upon user click on the choice item.
     */
    abstract fun onBind(choice: T, onChoiceSelected: (T) -> Unit)
}

/**
 * View holder for a choice with an icon and a description.
 * @param holderViewBinding the view binding containing the holder root view.
 */
private class ChoiceViewHolder<T : DialogChoice>(
    val holderViewBinding: ItemMultiChoiceBinding,
) : MultiChoiceViewHolder<T>(holderViewBinding.root) {

    override fun onBind(choice: T, onChoiceSelected: (T) -> Unit) {
        holderViewBinding.apply {
            root.isEnabled = choice.enabled
            root.setOnClickListener(if (choice.enabled) { { onChoiceSelected.invoke(choice) } } else null)

            choiceTitle.setText(choice.title)
            choiceDescription.apply {
                if (choice.description != null) {
                    visibility = View.VISIBLE
                    setText(choice.description)
                } else {
                    visibility = View.GONE
                }
            }
            choiceIcon.apply {
                if (choice.iconId != null) {
                    visibility = View.VISIBLE
                    setImageResource(choice.iconId)
                } else {
                    visibility = View.GONE
                    setImageResource(0)
                }
            }

            if (choice.enabled) {
                choiceTitle.alpha = ENABLED_ITEM_ALPHA
                choiceDescription.alpha = ENABLED_ITEM_ALPHA
                choiceIcon.alpha = ENABLED_ITEM_ALPHA
                choiceChevron.setImageResource(R.drawable.ic_chevron_right)
            } else {
                choiceTitle.alpha = DISABLED_ITEM_ALPHA
                choiceDescription.alpha = DISABLED_ITEM_ALPHA
                choiceIcon.alpha = DISABLED_ITEM_ALPHA
                choice.disabledIconId?.let { choiceChevron.setImageResource(it) }
            }
        }
    }
}

private const val ENABLED_ITEM_ALPHA = 1f
private const val DISABLED_ITEM_ALPHA = 0.5f

/**
 * View holder for a choice with only a title.
 * @param holderViewBinding the view binding containing the holder root view.
 */
private class SmallChoiceViewHolder<T : DialogChoice>(
    val holderViewBinding: ItemMultiChoiceSmallBinding,
) : MultiChoiceViewHolder<T>(holderViewBinding.root) {

    override fun onBind(choice: T, onChoiceSelected: (T) -> Unit) {
        holderViewBinding.apply {
            root.isEnabled = choice.enabled
            root.setOnClickListener(if (choice.enabled) { { onChoiceSelected.invoke(choice) } } else null)
            choiceTitle.setText(choice.title)
        }
    }
}

/** Base class for a dialog choice. */
open class DialogChoice(
    @field:StringRes val title: Int,
    @field:StringRes val description: Int? = null,
    @field:DrawableRes val iconId: Int? = null,
    val enabled: Boolean = true,
    @field:DrawableRes val disabledIconId: Int? = null,
)
