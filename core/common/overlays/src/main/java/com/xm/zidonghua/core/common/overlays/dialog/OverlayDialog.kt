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
package com.xm.zidonghua.core.common.overlays.dialog

import android.content.res.Configuration
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

import androidx.annotation.CallSuper
import androidx.annotation.StyleRes
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

import com.xm.zidonghua.core.base.addDumpTabulationLvl
import com.xm.zidonghua.core.common.overlays.R
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

import java.io.PrintWriter
import kotlin.math.min

/**
 * Controller for a dialog opened from a service as an overlay.
 *
 * This class ensure that all dialogs opened from a service will have the same behaviour. It provides basic lifecycle
 * alike methods to ease the view initialization/cleaning.
 */
abstract class OverlayDialog(@StyleRes theme: Int? = null) : BaseOverlay(theme, recreateOnRotation = true) {

    /** The Android InputMethodManger, for ensuring the keyboard dismiss on dialog dismiss. */
    private lateinit var inputMethodManager: InputMethodManager
    /** Touch listener hiding the software keyboard and propagating the touch event normally. */
    protected val hideSoftInputTouchListener = { view: View, _: MotionEvent ->
        hideSoftInput()
        view.performClick()
    }

    /** Tells if the dialog is visible. */
    private var isShown = false
    private var predictiveBackCallback: OnBackInvokedCallback? = null

    /**
     * The dialog currently displayed by this controller.
     * Null until [onDialogCreated] is called, or if it has been dismissed.
     */
    protected var dialog: BottomSheetDialog? = null
        private set

    /**
     * The coordinator layout of the dialog.
     * Null until [onDialogCreated] is called, or if the dialog has been dismissed.
     */
    protected var dialogCoordinatorLayout: CoordinatorLayout? = null
        private set

    /**
     * Creates the dialog shown by this controller.
     * Note that the cancelable value and the dismiss listener will be overridden with internal values once, so any
     * values for them defined here will not be kept.
     *
     * @return the builder for the dialog to be created.
     */
    protected abstract fun onCreateView(): ViewGroup

    /**
     * Setup the dialog view.
     * Called once the dialog is created and first show, it allows the implementation to initialize the content views.
     *
     * @param dialog the newly created dialog.
     */
    protected abstract fun onDialogCreated(dialog: BottomSheetDialog)

    final override fun onCreate() {
        inputMethodManager = context.getSystemService(InputMethodManager::class.java)

        dialog = BottomSheetDialog(context).apply {
            val view = onCreateView()

            setContentView(view)
            setCancelable(false)
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    this@OverlayDialog.back()
                    true
                } else {
                    false
                }
            }
            create()
            // New Android versions route system Back through this dispatcher, not OnKeyListener.
            if (Build.VERSION.SDK_INT >= 33) {
                predictiveBackCallback = OnBackInvokedCallback { this@OverlayDialog.back() }.also {
                    onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
                }
            }

            window?.apply {
                setType(OverlayManager.OVERLAY_WINDOW_TYPE)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                decorView.setOnTouchListener(hideSoftInputTouchListener)
            }

            dialogCoordinatorLayout = (view.parent.parent as CoordinatorLayout)
            dialogCoordinatorLayout?.let { coordinator ->
                val initialBottom = coordinator.paddingBottom
                // The window itself owns bars/cutouts. Only IME space belongs to this container.
                ViewCompat.setOnApplyWindowInsetsListener(coordinator) { container, insets ->
                    container.updatePadding(bottom = initialBottom + insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
                    WindowInsetsCompat.CONSUMED
                }
            }

            behavior.apply {
                state = BottomSheetBehavior.STATE_EXPANDED
                isDraggable = false
            }

            applyWindowLayout()
        }

        onDialogCreated(dialog!!)
    }

    @CallSuper
    override fun onStart() {
        if (isShown) return

        isShown = true
        dialog?.show()
        dialog?.applyWindowLayout()
    }

    @CallSuper
    override fun onPause() {
        super.onPause()
        hideSoftInput()
    }

    @CallSuper
    override fun onStop() {
        if (!isShown) return

        hideSoftInput()
        dialog?.hide()
        isShown = false
    }

    @CallSuper
    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) predictiveBackCallback?.let { callback ->
            dialog?.onBackInvokedDispatcher?.unregisterOnBackInvokedCallback(callback)
        }
        predictiveBackCallback = null
        dialog?.dismiss()
        dialog = null
    }

    /** Hide automatically the software keyboard when the provided view lose the focus. */
    fun hideSoftInputOnFocusLoss(view: View) {
        val previous = view.onFocusChangeListener
        view.setOnFocusChangeListener { v, hasFocus ->
            previous?.onFocusChange(v, hasFocus)
            if (view.id == v.id && !hasFocus) {
                hideSoftInput()
            }
        }
    }

    /** Hide the software keyboard. */
    private fun hideSoftInput() {
        dialog?.let {
            inputMethodManager.hideSoftInputFromWindow(it.window!!.decorView.windowToken, 0)
        }
    }

    private fun BottomSheetDialog.applyWindowLayout() {
        val config = displayConfigManager.displayConfig
        val safe = config.safeDrawingInsets
        val availableWidth = (config.sizePx.x - safe.left - safe.right).coerceAtLeast(1)
        val availableHeight = (config.sizePx.y - safe.top - safe.bottom).coerceAtLeast(1)
        val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val dialogWidth = if (landscape) getLandscapeDialogWidthPx().coerceAtMost(availableWidth)
            else min(availableWidth, context.resources.getDimensionPixelSize(R.dimen.overlay_dialog_portrait_width_max))

        window?.apply {
            WindowCompat.setDecorFitsSystemWindows(this, false)
            addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            attributes = attributes.apply {
                gravity = Gravity.TOP or Gravity.START
                x = safe.left
                y = safe.top
                width = availableWidth
                height = availableHeight
                if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        findViewById<View>(com.google.android.material.R.id.container)?.fitsSystemWindows = false
        dialogCoordinatorLayout?.fitsSystemWindows = false
        behavior.maxHeight = availableHeight

        findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)?.let { bottomSheet ->
            bottomSheet.fitsSystemWindows = false
            (bottomSheet.layoutParams as? CoordinatorLayout.LayoutParams)?.apply {
                width = dialogWidth
                // Behavior owns vertical placement. BOTTOM gravity would apply its offset twice.
                // An exact height also gives weighted form/list content a real viewport.
                height = ViewGroup.LayoutParams.MATCH_PARENT
                gravity = if (landscape) Gravity.END or Gravity.TOP else Gravity.TOP or Gravity.CENTER_HORIZONTAL
                bottomSheet.layoutParams = this
            }
        }
        dialogCoordinatorLayout?.let(ViewCompat::requestApplyInsets)
    }

    private fun getLandscapeDialogWidthPx(): Int {
        val resources = context.resources
        val displayWidth = displayConfigManager.displayConfig.sizePx.x
        val preferredWidth = (displayWidth * LANDSCAPE_DIALOG_WIDTH_RATIO).toInt()
        val minWidth = resources.getDimensionPixelSize(R.dimen.overlay_dialog_landscape_width_min)
        val maxWidth = resources.getDimensionPixelSize(R.dimen.overlay_dialog_landscape_width_max)

        return min(preferredWidth.coerceIn(minWidth, maxWidth), displayWidth)
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        super.dump(writer, prefix)
        val contentPrefix = prefix.addDumpTabulationLvl()

        writer.append(contentPrefix)
            .append("isDialogShown=$isShown; ")
            .println()
    }
}

private const val LANDSCAPE_DIALOG_WIDTH_RATIO = 0.45f
