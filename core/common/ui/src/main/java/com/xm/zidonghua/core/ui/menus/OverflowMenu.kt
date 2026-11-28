package com.xm.zidonghua.core.ui.menus

import android.view.Menu
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.StringRes
import androidx.annotation.DrawableRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.PopupMenu
import com.xm.zidonghua.core.ui.R

data class OverflowMenuAction(
    @param:StringRes val title: Int,
    val enabled: Boolean = true,
    @param:DrawableRes val icon: Int = 0,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/** The same anchored menu for Activity lists, overlay lists and debug panels. */
fun View.showOverflowMenu(actions: List<OverflowMenuAction>): PopupMenu? {
    if (!isAttachedToWindow || !isShown || !isEnabled || actions.isEmpty()) return null
    (getTag(R.id.tag_overflow_menu) as? PopupMenu)?.dismiss()
    // Floating windows may allow off-screen layout, so left alignment can clip a
    // menu at the screen edge. Align every overflow menu to its button's end.
    val popup = PopupMenu(ContextThemeWrapper(context, R.style.AppTheme), this, Gravity.END)
    actions.forEachIndexed { index, action ->
        popup.menu.add(Menu.NONE, index + 1, index, action.title).apply {
            isEnabled = action.enabled
            if (action.icon != 0) setIcon(action.icon)
            if (action.destructive) title = android.text.SpannableString(title).apply {
                setSpan(android.text.style.ForegroundColorSpan(com.google.android.material.color.MaterialColors.getColor(
                    this@showOverflowMenu, androidx.appcompat.R.attr.colorError)), 0, length, 0)
            }
        }
    }
    popup.setForceShowIcon(actions.any { it.icon != 0 })
    val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) { popup.dismiss() }
    }
    val observer = viewTreeObserver
    val visibility = ViewTreeObserver.OnGlobalLayoutListener { if (!isShown) popup.dismiss() }
    addOnAttachStateChangeListener(attachment)
    observer.addOnGlobalLayoutListener(visibility)
    setTag(R.id.tag_overflow_menu, popup)
    popup.setOnDismissListener {
        removeOnAttachStateChangeListener(attachment)
        if (observer.isAlive) observer.removeOnGlobalLayoutListener(visibility)
        if (getTag(R.id.tag_overflow_menu) === popup) setTag(R.id.tag_overflow_menu, null)
    }
    popup.setOnMenuItemClickListener { item ->
        val action = actions.getOrNull(item.itemId - 1)
        if (action == null || !action.enabled) false
        else {
            popup.dismiss()
            action.onClick()
            true
        }
    }
    popup.show()
    return popup
}
