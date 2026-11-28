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
package com.xm.zidonghua.core.common.overlays.menu.implementation

import com.xm.zidonghua.core.common.overlays.menu.MenuItemHelp
import com.xm.zidonghua.core.common.overlays.R as HelpR
import android.view.LayoutInflater
import com.xm.zidonghua.core.ui.utils.applySafeDrawingMargins
import android.view.View
import android.view.ViewGroup

import com.xm.zidonghua.core.common.overlays.databinding.OverlayPositionSelectionMenuBinding
import com.xm.zidonghua.core.common.overlays.databinding.OverlayPositionSelectionViewBinding
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.common.overlays.R
import com.xm.zidonghua.core.ui.utils.AutoHideAnimationController
import com.xm.zidonghua.core.ui.views.itembrief.ItemBriefDescription
import com.xm.zidonghua.core.ui.views.itembrief.renderers.ClickDescription
import com.xm.zidonghua.core.ui.views.itembrief.renderers.SwipeDescription

/**
 * [OverlayMenu] implementation for displaying the click area selection menu and its overlay view.
 *
 * This class will display the overlay menu for selecting the positions for an action. The overlay view
 * displayed between the menu and the activity shows those positions.
 *
 * @param itemBriefDescription the description of the action positions to edit.
 * @param onConfirm listener on the validation of the actions positions.
 * @param onDismiss listener on dismiss of the position selection.
 */
class PositionSelectorMenu(
    private val itemBriefDescription: ItemBriefDescription,
    private val onConfirm: (ItemBriefDescription) -> Unit,
    private val onDismiss: (() -> Unit)? = null,
) : OverlayMenu() {

    /** The view binding for the overlay menu. */
    private lateinit var viewBinding: OverlayPositionSelectionMenuBinding
    /** The view binding for the position selector. */
    private lateinit var selectorViewBinding: OverlayPositionSelectionViewBinding

    /** Controls the instructions in and out animations. */
    private lateinit var instructionsAnimationController: AutoHideAnimationController

    private var confirmListener: (() -> Unit)? = null
    private var cancelListener: (() -> Unit)? = null

    override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup {
        viewBinding = OverlayPositionSelectionMenuBinding.inflate(layoutInflater)
        selectorViewBinding = OverlayPositionSelectionViewBinding.inflate(layoutInflater)

        instructionsAnimationController = AutoHideAnimationController().apply {
            attachToView(
                selectorViewBinding.layoutInstructions,
                AutoHideAnimationController.ScreenSide.TOP,
            )
        }

        return viewBinding.root
    }

    override fun onCreateOverlayView(): View {
        selectorViewBinding.layoutInstructions.applySafeDrawingMargins { displayConfigManager.displayConfig.safeDrawingInsets }

        return selectorViewBinding.root
    }

    override fun onStart() {
        super.onStart()
        setActionDescription(itemBriefDescription)
    }

    override fun onScreenOverlayVisibilityChanged(isVisible: Boolean) {
        if (isVisible) instructionsAnimationController.showOrResetTimer()
    }

    override fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
        R.id.btn_confirm -> menuHelp(view, HelpR.string.menu_help_position_confirm)
        R.id.btn_cancel -> menuHelp(view, HelpR.string.menu_help_position_cancel)
        else -> super.menuItemHelp(view)
    }

    override fun onMenuItemClicked(viewId: Int) {
        when (viewId) {
            R.id.btn_confirm -> confirmListener?.invoke()
            R.id.btn_cancel -> cancelListener?.invoke()
        }
    }

    private fun setActionDescription(description: ItemBriefDescription) {
        when (description) {
            is ClickDescription -> setClickDescription(description)
            is SwipeDescription -> setSwipeDescription(description)
        }

        instructionsAnimationController.showOrResetTimer()
    }

    private fun setClickDescription(description: ClickDescription) {
        selectorViewBinding.textInstructions.setText(R.string.toast_configure_single_click)
        selectorViewBinding.positionSelector.apply {
            setDescription(description)
            onTouchListener = { position ->
                setClickDescription(description.copy(position = position))
            }
        }

        setConfirmEnabledState(description.position != null) {
            onPositionSelectionCompleted(description)
        }
        setCancelListener {
            dismiss()
        }
    }

    private fun setSwipeDescription(description: SwipeDescription) {
        if (description.from == null) {
            toSelectSwipeFromState(description)
        } else {
            toSelectSwipeToState(description)
        }
    }

    private fun toSelectSwipeFromState(description: SwipeDescription) {
        selectorViewBinding.textInstructions.setText(R.string.toast_configure_swipe_from)
        selectorViewBinding.positionSelector.apply {
            setDescription(description)
            onTouchListener = { position ->
                toSelectSwipeFromState(description.copy(from = position))
            }
        }

        setConfirmEnabledState(description.from != null) {
            toSelectSwipeToState(description)
            instructionsAnimationController.showOrResetTimer()
        }
        setCancelListener {
            dismiss()
        }
    }

    private fun toSelectSwipeToState(description: SwipeDescription) {
        selectorViewBinding.textInstructions.setText(R.string.toast_configure_swipe_to)
        selectorViewBinding.positionSelector.apply {
            setDescription(description)
            onTouchListener = { position ->
                toSelectSwipeToState(description.copy(to = position))
            }
        }

        setConfirmEnabledState(description.to != null) {
            onPositionSelectionCompleted(description)
        }
        setCancelListener {
            toSelectSwipeFromState(description.copy(to = null))
            instructionsAnimationController.showOrResetTimer()
        }
    }

    private fun onPositionSelectionCompleted(description: ItemBriefDescription) {
        backAndThen { onConfirm(description) }
    }

    private fun dismiss() {
        backAndThen { onDismiss?.invoke() }
    }

    private fun setConfirmEnabledState(isEnabled: Boolean, action: (() -> Unit)? = null) {
        confirmListener = action
        setMenuItemViewEnabled(viewBinding.btnConfirm, enabled = isEnabled, clickable = isEnabled)
    }

    private fun setCancelListener(action: (() -> Unit)) {
        cancelListener = action
    }
}
