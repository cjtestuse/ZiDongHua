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
package com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar

import android.content.res.Configuration
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager

import androidx.annotation.CallSuper
import androidx.annotation.StyleRes
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle

import com.xm.zidonghua.core.common.overlays.databinding.DialogBaseNavBarBinding
import com.xm.zidonghua.core.common.overlays.databinding.ViewBottomNavBarBinding
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding

import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.navigation.NavigationBarView

abstract class NavBarDialog(@StyleRes theme: Int) : OverlayDialog(theme) {

    /** Map of navigation bar item id to their content view. */
    private val contentMap: MutableMap<Int, NavBarDialogContent> = mutableMapOf()

    /**
     * Keeps the bottom navigation out of the way while the keyboard is visible.
     */
    private var keyboardAdjustListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private var selectedPageOnRecreation: Int? = null

    private lateinit var baseViewBinding: DialogBaseNavBarBinding
    protected lateinit var navBarView: NavigationBarView
    lateinit var listActions: EditorListActions
        private set
    lateinit var topBarBinding: IncludeDialogNavigationTopBarBinding

    abstract fun inflateMenu(navBarView: NavigationBarView)

    abstract fun onCreateContent(navItemId: Int): NavBarDialogContent

    abstract fun onDialogButtonPressed(buttonType: DialogNavigationButton)

    open fun onContentViewChanged(navItemId: Int) = Unit

    override fun onCreateView(): ViewGroup {
        baseViewBinding = DialogBaseNavBarBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                buttonSave.setDebouncedOnClickListener { handleButtonClick(DialogNavigationButton.SAVE) }
                buttonDismiss.setDebouncedOnClickListener { handleButtonClick(DialogNavigationButton.DISMISS) }
                buttonDelete.setDebouncedOnClickListener { handleButtonClick(DialogNavigationButton.DELETE) }
            }
        }
        topBarBinding = baseViewBinding.layoutTopBar
        listActions = EditorListActions(topBarBinding, baseViewBinding.creationButtons)

        // In portrait, we need to inject the navigation view as a child of the dialog's CoordinatorLayout in order to
        // correctly handle the dialog scrolling behaviour without moving the navigation view from the bottom.
        // This issue does not occurs in landscape mode, as the NavigationBar is replaced by a NavigationRail, which
        // is sticky to the dialog start.
        if (displayConfigManager.displayConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
            navBarView = ViewBottomNavBarBinding.inflate(LayoutInflater.from(context)).root
        } else {
            navBarView = baseViewBinding.navBar
                ?: throw IllegalStateException("Landscape layout must contains a NavigationRailView")
        }

        // Generic setup of the navigation
        navBarView.apply {
            inflateMenu(this)
            selectedPageOnRecreation?.takeIf { menu.findItem(it) != null }?.let { selectedItemId = it }
            isVisible = menu.size() > 1
            setOnItemSelectedListener { item ->
                updateContentView(item.itemId)
                true
            }
        }

        return baseViewBinding.root
    }

    @CallSuper
    override fun onDialogCreated(dialog: BottomSheetDialog) {
        // Keep the app bar fixed in the safe area; resize the scrollable form above the IME.
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )

        // Setup dialog views. We need to do it here as it is the first place where the dialog is created and where we
        // can access its views.
        if (displayConfigManager.displayConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
            setupPortraitViews()
        }

        updateContentView(
            itemId = navBarView.selectedItemId,
            forceUpdate = true,
        )
    }

    override fun onStart() {
        super.onStart()
        contentMap[navBarView.selectedItemId]?.resume()
    }

    override fun onStop() {
        super.onStop()
        contentMap[navBarView.selectedItemId]?.pause()
    }

    override fun onDestroy() {
        selectedPageOnRecreation = if (isRecreatingView) navBarView.selectedItemId else null
        keyboardAdjustListener?.let { listener ->
            dialogCoordinatorLayout?.viewTreeObserver?.removeOnGlobalLayoutListener(listener)
            keyboardAdjustListener = null
        }
        contentMap.values.forEach { content ->
            content.destroy()
        }
        contentMap.clear()
        super.onDestroy()
    }

    protected fun setMissingInputBadge(navItemId: Int, haveMissingInput: Boolean) {
        navBarView.getOrCreateBadge(navItemId).isVisible = haveMissingInput
    }

    private fun setupPortraitViews() {
        dialogCoordinatorLayout?.apply {
            val hasNavigation = navBarView.menu.size() > 1
            baseViewBinding.navigationSpacer?.isVisible = hasNavigation
            // These siblings must sit above the modal sheet, whose elevation is theme-dependent.
            // Derive their layer from the existing surface instead of a fixed, excessive 100dp Z.
            val surfaceLayer = (0 until childCount).maxOfOrNull { getChildAt(it).z } ?: 0f
            val controlsLayer = surfaceLayer + resources.displayMetrics.density
            navBarView.translationZ = controlsLayer
            // Add the navigation bar.
            addView(
                navBarView,
                CoordinatorLayout.LayoutParams(
                    CoordinatorLayout.LayoutParams.MATCH_PARENT,
                    CoordinatorLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = Gravity.BOTTOM
                }
            )

            keyboardAdjustListener = ViewTreeObserver.OnGlobalLayoutListener {
                val imeHeight = ViewCompat.getRootWindowInsets(this)
                    ?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                navBarView.isVisible = hasNavigation && imeHeight == 0
                // Only real destinations reserve space. Single-page recording
                // review has no navigation, and the IME owns its own space.
                baseViewBinding.navigationSpacer?.isVisible = hasNavigation && imeHeight == 0
            }
            viewTreeObserver.addOnGlobalLayoutListener(keyboardAdjustListener)
        }
    }

    private fun createContentView(itemId: Int): NavBarDialogContent =
        onCreateContent(itemId).apply {
            create(this@NavBarDialog, baseViewBinding.dialogContent, itemId)
        }

    private fun updateContentView(itemId: Int, forceUpdate: Boolean = false) {
        if (!forceUpdate && navBarView.selectedItemId == itemId) return

        // Get the current content and stop it, if any.
        contentMap[navBarView.selectedItemId]?.apply {
            pause()
            stop()
        }

        // Get new content. If it does not exist yet, create it.
        var content = contentMap[itemId]
        if (content == null) {
            content = createContentView(itemId)
            contentMap[itemId] = content
        }

        content.start()
        onContentViewChanged(itemId)

        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) content.resume()
    }

    internal fun debounceInteraction(interaction: () -> Unit) {
        debounceUserInteraction(interaction)
    }

    private fun handleButtonClick(buttonType: DialogNavigationButton) {
        // First notify the contents.
        contentMap.values.forEach { contentInfo ->
            contentInfo.onDialogButtonClicked(buttonType)
        }

        // Then, notify the dialog
        onDialogButtonPressed(buttonType)
    }
}
