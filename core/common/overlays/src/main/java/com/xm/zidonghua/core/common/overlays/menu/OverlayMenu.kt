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
package com.xm.zidonghua.core.common.overlays.menu

import com.xm.zidonghua.core.ui.typography.InterfaceDisplaySettings
import com.xm.zidonghua.core.ui.typography.InterfaceTextSizeController

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Region
import android.os.Build
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

import androidx.annotation.CallSuper
import androidx.annotation.IdRes
import androidx.annotation.StyleRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.forEach
import androidx.core.view.doOnPreDraw
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

import com.xm.zidonghua.core.base.addDumpTabulationLvl
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.base.extensions.disableMoveAnimations
import com.xm.zidonghua.core.base.extensions.doWhenMeasured
import com.xm.zidonghua.core.base.extensions.safeAddView
import com.xm.zidonghua.core.base.extensions.safeRemoveView
import com.xm.zidonghua.core.base.extensions.safeUpdateViewLayout
import com.xm.zidonghua.core.common.overlays.R
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.common.overlays.di.OverlaysEntryPoint
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.common.overlays.menu.implementation.common.OverlayMenuAnimations
import com.xm.zidonghua.core.common.overlays.menu.implementation.common.OverlayMenuMoveTouchEventHandler
import com.xm.zidonghua.core.common.overlays.menu.implementation.common.OverlayMenuPositionDataSource
import com.xm.zidonghua.core.common.overlays.menu.implementation.common.OverlayMenuResizeController

import dagger.hilt.EntryPoints
import java.io.PrintWriter

/**
 * Controller for a menu displayed as an overlay shown from a service.
 *
 * This class ensure that all overlay menu opened from a service will have the same behaviour. It provides basic
 * lifecycle alike methods to ease the view initialization/cleaning, as well as a menu item enabling/disabling
 * management and the moving of the menu by pressing the move item. It also provides the management of an overlay view,
 * a view that can be shown/hide as an overlay over the currently displayed activity.
 *
 * Using this class impose some restrictions on the provided views:
 * - The root layout must be a FrameLayout with the size set to wrap content.
 * - The root layout must have only one child. This child should show the background of the overlay window and should
 * have the view id [R.id.menu_background].
 * - The layout containing all menu buttons should have the view id [R.id.menu_items].
 *
 * Two menu items are supported by default and are not mandatory (if you don't need it, don't declare it in your layout).
 * Those items must be a direct child of [R.id.menu_items]:
 * - [R.id.btn_move]: the button allowing the move the overlay menu when drag and drop by the user.
 * - [R.id.btn_hide_overlay]: the button allowing to show/hide the overlay view on the screen. When hidden, the user can
 * click on the activity overlaid.
 *
 * The overlay view is created by the abstract method [onCreateOverlayView]. This view can be shown/hidden on a press by
 * the user on the [R.id.btn_hide_overlay] button.
 *
 * The position of the menu is saved in the [android.content.SharedPreferences] for each orientation.
 */
abstract class OverlayMenu(
    @StyleRes theme: Int? = com.xm.zidonghua.core.ui.R.style.AppTheme,
    private val recreateOverlayViewOnRotation: Boolean = false,
) : BaseOverlay(theme = theme, recreateOnRotation = false) {

    /** The base layout parameters of the menu layout & overlay view. */
    private val baseLayoutParams: WindowManager.LayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        OverlayManager.OVERLAY_WINDOW_TYPE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        disableMoveAnimations()
        // Clamp in physical screen space; do not add system-bar offsets a second time.
        if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    /** The layout parameters of the menu layout. */
    private val menuLayoutParams: WindowManager.LayoutParams =
        WindowManager.LayoutParams().apply { copyFrom(baseLayoutParams) }

    private val animations: OverlayMenuAnimations = OverlayMenuAnimations()
    private var layoutCommit: DiagnosticSpan? = null
    private var compactLayout: ViewGroup? = null
    private var compactParams: WindowManager.LayoutParams? = null
    private var compactSize = Size(0, 0)
    private var compactMode = false
    private var embeddedControls = false
    private var presentation = kotlinx.coroutines.CompletableDeferred(true)
    private var presentationJob: kotlinx.coroutines.Job? = null
    private var presentationGeneration = 0L

    /** Fixed buffers are allocated while idle; execution never resizes either surface. */
    @SuppressLint("ClickableViewAccessibility")
    protected fun prepareCompactMenu(layout: ViewGroup, move: View): Boolean {
        if (compactLayout != null) return true
        val params = WindowManager.LayoutParams().apply {
            copyFrom(baseLayoutParams)
            if (Build.VERSION.SDK_INT >= 35) setFrameRateBoostOnTouchEnabled(boostMenuFrameRateOnTouch)
            gravity = Gravity.TOP or Gravity.START
            alpha = 0f
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            x = menuLayoutParams.x; y = menuLayoutParams.y
        }
        layout.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        compactLayout = layout; compactParams = params
        measureCompactMenu()
        if (Build.VERSION.SDK_INT >= 33) {
            // One stable surface owns both content states and their matching input region.
            // No surface resize, second window or independently applied alpha/input flags.
            embeddedControls = true
            (menuLayout as android.widget.FrameLayout).addView(layout,
                android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT))
            layout.visibility = View.INVISIBLE
            forceWindowResize()
            move.setOnTouchListener { _, event -> moveTouchEventHandler.onTouchEvent(menuLayout, event) }
            return true
        }
        if (!windowManager.safeAddView(layout, params)) {
            compactLayout = null; compactParams = null
            return false
        }
        move.setOnTouchListener { _, event -> moveTouchEventHandler.onTouchEvent(layout, event) }
        return true
    }

    protected fun setCompactMenuMode(compact: Boolean): Boolean {
        if (compactLayout == null) return false
        if (compactMode == compact) return true
        compactMode = compact
        val previousPosition = Point(menuLayoutParams.x, menuLayoutParams.y)
        clampMenuPosition(previousPosition, getCurrentMenuSize())
        if (embeddedControls && (previousPosition.x != menuLayoutParams.x || previousPosition.y != menuLayoutParams.y))
            windowManager.safeUpdateViewLayout(menuLayout, menuLayoutParams)
        DiagnosticLog.traceSync(DiagnosticOperation.OVERLAY_LAYOUT,
            mapOf(DiagnosticMetric.MODE to 1L, DiagnosticMetric.ACTIVE to if (compact) 1L else 0L), sampled = false) { _ ->
            applyMenuWindowModes(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        requestMenuPresentation()
        return true
    }

    private fun requestMenuPresentation() {
        if (compactLayout == null || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        presentationJob?.cancel()
        presentation.complete(false)
        val ticket = kotlinx.coroutines.CompletableDeferred<Boolean>()
        presentation = ticket
        val generation = ++presentationGeneration
        val target = if (!embeddedControls && compactMode) checkNotNull(compactLayout) else menuLayout
        presentationJob = lifecycleScope.launch {
            try {
                val ready = DiagnosticLog.trace(DiagnosticOperation.UI_FRAME_HANDOFF,
                    mapOf(DiagnosticMetric.INDEX to generation, DiagnosticMetric.ACTIVE to if (compactMode) 1L else 0L),
                    sampled = false) { span ->
                    span.phase(DiagnosticPhase.WAITING_FOR_FRAME)
                    val frameCommitted = target.awaitMenuFrameCommit()
                    val committed = if (frameCommitted) {
                        span.phase(DiagnosticPhase.WAITING_FOR_INPUT_STATE)
                        val location = IntArray(2)
                        target.getLocationOnScreen(location)
                        val size = if (compactMode) compactSize else resizeController.measureMenuSize()
                        val expected = Region(location[0], location[1], location[0] + size.width, location[1] + size.height)
                        fun windowId(view: View): Int = view.createAccessibilityNodeInfo().let { node ->
                            try { node.windowId } finally { node.recycle() }
                        }
                        val hiddenWindow = if (embeddedControls) null
                            else windowId(if (compactMode) menuLayout else checkNotNull(compactLayout))
                        EntryPoints.get(context.applicationContext, OverlaysEntryPoint::class.java)
                            .overlayInputState().awaitRegion(windowId(target), expected, hiddenWindow)
                    } else frameCommitted
                    if (!committed) span.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.UI_NOT_READY)
                    committed
                }
                ticket.complete(ready)
            } finally { ticket.complete(false) }
        }
    }

    /** Every caller shares this transition's acknowledgement; awaiting does not request another frame. */
    protected suspend fun awaitMenuPresentation(): Boolean {
        while (true) {
            val ticket = presentation
            val ready = ticket.await()
            if (ticket === presentation) return ready
        }
    }

    private fun measureCompactMenu() {
        val root = compactLayout ?: return
        (root.findViewById<View>(R.id.menu_items) as? LinearLayout)?.orientation =
            if (displayConfigManager.displayConfig.sizePx.x > displayConfigManager.displayConfig.sizePx.y)
                LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        root.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        compactSize = Size(root.measuredWidth, root.measuredHeight)
        compactParams?.apply { width = compactSize.width; height = compactSize.height }
    }

    private fun applyMenuWindowModes(shown: Boolean) {
        val compact = compactLayout ?: return
        if (embeddedControls) {
            menuBackground.visibility = if (shown && !compactMode) View.VISIBLE else View.INVISIBLE
            compact.visibility = if (shown && compactMode) View.VISIBLE else View.INVISIBLE
            menuBackground.importantForAccessibility = if (shown && !compactMode)
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            compact.importantForAccessibility = if (shown && compactMode)
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            val size = if (compactMode) compactSize else resizeController.measureMenuSize()
            val touchable = if (shown) Region(0, 0, size.width, size.height) else Region()
            menuLayout.doOnAttach {
                if (Build.VERSION.SDK_INT >= 33) it.rootSurfaceControl?.setTouchableRegion(touchable)
            }
            return
        }
        (menuLayout as? OverlayMenuLayout)?.pauseContentDrawing(!shown || compactMode)
        fun apply(view: ViewGroup, params: WindowManager.LayoutParams, active: Boolean) {
            params.alpha = if (active) 1f else 0f
            params.flags = if (active) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            view.importantForAccessibility = if (active) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            windowManager.safeUpdateViewLayout(view, params)
        }
        compactParams?.apply { x = menuLayoutParams.x; y = menuLayoutParams.y }
        apply(menuLayout, menuLayoutParams, shown && !compactMode)
        apply(compact, checkNotNull(compactParams), shown && compactMode)
    }

    internal var resumeOnceShown: Boolean = false
        private set
    internal var destroyOnceHidden: Boolean = false
        private set

    /** The Android window manager. Used to add/remove the overlay menu and view. */
    private lateinit var windowManager: WindowManager

    /** The root view of the menu overlay. Retrieved from [onCreateMenu] implementation. */
    private lateinit var menuLayout: ViewGroup
    /** The view displaying the background of the overlay. */
    private lateinit var menuBackground: ViewGroup
    /** The view containing the buttons as direct children. */
    private lateinit var buttonsContainer: ViewGroup
    /** Handles the window size computing when animating a resize of the overlay. */
    private lateinit var resizeController: OverlayMenuResizeController
    /** Handles the touch events on the move button. */
    private lateinit var moveTouchEventHandler: OverlayMenuMoveTouchEventHandler

    /** Handles the save/load of the position of the menus. */
    private val positionDataSource: OverlayMenuPositionDataSource by lazy {
        EntryPoints.get(context.applicationContext, OverlaysEntryPoint::class.java)
            .overlayMenuPositionDataSource()
    }

    /** Value of the alpha for a disabled item view in the menu. */
    private var disabledItemAlpha: Float = 1f

    /** The hide overlay button, if provided. */
    private var hideOverlayButton: ImageButton? = null
    /** The move button, if provided. */
    private var moveButton: View? = null
    private var menuHelpDialog: AlertDialog? = null
    private var textSizeController: InterfaceTextSizeController? = null
    private var stopTextSizeObservation: (() -> Unit)? = null
    private val typographyHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val refreshTextSize = Runnable {
        if (lifecycle.currentState == Lifecycle.State.DESTROYED) return@Runnable
        refreshUiContext()
        textSizeController?.apply(context)
        if (canResizeWindow()) forceWindowResize()
    }

    /**
     * The view to be displayed between the current activity and the overlay menu.
     * It can be shown/hidden by pressing on the menu item with the id [R.id.btn_hide_overlay]. If null, pressing this
     * button will have no effect.
     */
    protected var screenOverlayView: View? = null
    /** The layout parameters of the overlay view. */
    private lateinit var overlayLayoutParams: WindowManager.LayoutParams

    /**
     * Creates the root view of the menu overlay.
     *
     * @param layoutInflater the Android layout inflater.
     *
     * @return the menu root view. It MUST contains a view group within a depth of 2 that contains all menu items in
     *         order for move and hide to work as expected.
     */
    protected abstract fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup

    /** Static execution controls need no touch-triggered display refresh-rate boost. */
    protected open val boostMenuFrameRateOnTouch: Boolean = true

    /**
     * Creates the view to be displayed between the current activity and the overlay menu.
     * It can be shown/hidden by pressing on the menu item with the id [R.id.btn_hide_overlay]. If null, pressing this
     * button will have no effect.
     *
     * @return the overlay view, or null if none is required.
     */
    protected open fun onCreateOverlayView(): View? = null

    /** Tells if the overlay view should be animated when shown/hidden. True by default. */
    protected open fun animateOverlayView(): Boolean = true

    /**
     * Creates the layout parameters for the [screenOverlayView].
     * Default implementation uses the same parameters as the floating menu, but in fullscreen.
     *
     * @return the layout parameters to apply to the overlay view.
     */
    protected open fun onCreateOverlayViewLayoutParams(): WindowManager.LayoutParams = WindowManager.LayoutParams().apply {
        copyFrom(baseLayoutParams)
        displayConfigManager.displayConfig.sizePx.let { size ->
            width = size.x
            height = size.y
        }
    }

    @CallSuper
    @SuppressLint("ResourceType")
    override fun onCreate() {
        windowManager = context.getSystemService(WindowManager::class.java)!!
        if (Build.VERSION.SDK_INT >= 35)
            menuLayoutParams.setFrameRateBoostOnTouchEnabled(boostMenuFrameRateOnTouch)
        disabledItemAlpha = context.resources.getFraction(R.dimen.alpha_menu_item_disabled, 1, 1)

        // First, call implementation methods to check what we should display
        menuLayout = onCreateMenu(context.getSystemService(LayoutInflater::class.java))
        screenOverlayView = onCreateOverlayView()
        overlayLayoutParams = onCreateOverlayViewLayoutParams()

        // Set the clicks listener on the menu items
        menuBackground = menuLayout.findViewById(R.id.menu_background)
        buttonsContainer = menuLayout.findViewById(R.id.menu_items)
        // The resize controller owns the only layout transition. Ancestor transitions
        // otherwise continue animating stale bounds after the window has already shrunk.
        fun removeParentTransitions(group: ViewGroup) {
            if (group === buttonsContainer) return
            group.layoutTransition = null
            for (index in 0 until group.childCount)
                (group.getChildAt(index) as? ViewGroup)?.let(::removeParentTransitions)
        }
        removeParentTransitions(menuLayout)
        val helpButton = LayoutInflater.from(context).inflate(R.layout.overlay_menu_help_button, buttonsContainer, false)
        val moveIndex = (0 until buttonsContainer.childCount).firstOrNull {
            buttonsContainer.getChildAt(it).id == R.id.btn_move
        } ?: buttonsContainer.childCount
        buttonsContainer.addView(helpButton, moveIndex)
        setupButtons(buttonsContainer)
        applyButtonsContainerLayout()

        // Setup the touch event handler for the move button
        moveTouchEventHandler = OverlayMenuMoveTouchEventHandler(::updateMenuPosition)

        // Restore the last menu position, if any.
        menuLayoutParams.gravity = Gravity.TOP or Gravity.START
        overlayLayoutParams.gravity = Gravity.TOP or Gravity.START
        loadMenuPosition(displayConfigManager.displayConfig.orientation)
        moveButton?.isVisible = true

        // Handle window resize animations
        resizeController = OverlayMenuResizeController(
            backgroundViewGroup = menuBackground,
            resizedContainer = buttonsContainer,
            maximumSize = getWindowMaximumSize(menuBackground),
            windowResizer = ::onNewWindowSize,
        )
        textSizeController = InterfaceTextSizeController(
            listOfNotNull(menuLayout, screenOverlayView),
        ).also { it.apply(context) }
        stopTextSizeObservation = InterfaceDisplaySettings(context).observe {
            typographyHandler.removeCallbacks(refreshTextSize)
            typographyHandler.post(refreshTextSize)
        }

        // Add the overlay, if any. It needs to be below the menu or user won't be able to click on the menu.
        screenOverlayView?.let {
            if (animateOverlayView()) it.visibility = View.GONE
            if (!windowManager.safeAddView(it, overlayLayoutParams)) {
                finish()
                return
            }
        }

        // Add the menu view to the window manager, but hidden
        if (animateOverlayView()) menuBackground.visibility = View.GONE
        if (!windowManager.safeAddView(menuLayout, menuLayoutParams)) {
            finish()
            return
        }
    }

    private fun setupButtons(buttonsContainer: ViewGroup) {
        buttonsContainer.forEach { view ->
            @SuppressLint("ClickableViewAccessibility") // View is only drag and drop, no click
            when (view.id) {
                R.id.btn_menu_help -> view.setDebouncedOnClickListener { showMenuHelp() }
                R.id.btn_move -> {
                    moveButton = view
                    view.setOnTouchListener { _: View, event: MotionEvent -> onMoveTouched(event) }
                }
                R.id.btn_hide_overlay -> {
                    hideOverlayButton = (view as ImageButton)
                    setOverlayViewVisibility(true)
                    view.setOnClickListener { onToggleOverlayVisibilityClicked() }
                }
                else -> view.setDebouncedOnClickListener { v ->
                    onMenuItemClicked(v.id)
                }
            }
        }
    }

    /** Input routing only: no coordinates, labels, screen content or MOVE samples. */
    @SuppressLint("ClickableViewAccessibility")
    protected fun observeMenuTouch(view: View) {
        view.setOnTouchListener { target, event ->
            if (event.actionMasked in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) {
                val state = (if (target.isClickable) 1 else 0) or
                    (if (target.isEnabled) 2 else 0) or (if (target.isFocused) 4 else 0) or
                    (if (target.isFocusableInTouchMode) 8 else 0) or
                    (if (target.hasWindowFocus()) 16 else 0) or (if (target.isPressed) 32 else 0)
                DiagnosticLog.record(DiagnosticEvent.UI_TOUCH, mapOf(
                    DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
                    DiagnosticMetric.INDEX to target.id.toLong(),
                    DiagnosticMetric.MODE to event.actionMasked.toLong(),
                    DiagnosticMetric.FLAGS to event.flags.toLong(),
                    DiagnosticMetric.CONFIG_FLAGS to state.toLong(),
                    DiagnosticMetric.PHASE to lifecycle.currentState.ordinal.toLong(),
                ))
            }
            false
        }
    }

    final override fun start() {
        if (lifecycle.currentState != Lifecycle.State.CREATED) return
        if (animations.showAnimationIsRunning) return

        super.start()
        loadMenuPosition(displayConfigManager.displayConfig.orientation)
        // Commit the destination geometry before its first visible frame.
        forceWindowResize()

        // Start the show animation for the menu
        Log.d(TAG, "Start show overlay ${hashCode()} animation...")

        val animatedOverlayView = if (animateOverlayView()) screenOverlayView else null
        menuLayout.visibility = View.VISIBLE
        menuBackground.visibility = View.VISIBLE
        animatedOverlayView?.visibility = View.VISIBLE
        applyMenuWindowModes(true)
        requestMenuPresentation()
        animations.startShowAnimation(menuBackground, animatedOverlayView) {
            Log.d(TAG, "Show overlay ${hashCode()} animation ended")

            if (resumeOnceShown) {
                resumeOnceShown = false
                resume()
            }
        }
    }

    final override fun resume() {
        if (lifecycle.currentState == Lifecycle.State.CREATED) start()
        if (lifecycle.currentState != Lifecycle.State.STARTED) return

        if (animations.showAnimationIsRunning) {
            Log.d(TAG, "Show overlay ${hashCode()} animation is running, delaying resume...")
            resumeOnceShown = true
            return
        }

        forceWindowResize()

        super.resume()
    }

    final override fun pause() {
        // A child can open while this menu is still animating in. Its delayed resume must be revoked.
        resumeOnceShown = false
        super.pause()
    }

    final override fun stop() {
        presentationJob?.cancel()
        presentation.complete(false)
        applyMenuWindowModes(false)
        dismissMenuHelp()
        layoutCommit?.finish(DiagnosticOutcome.CANCELLED, DiagnosticReason.STALE_SESSION)
        layoutCommit = null
        resumeOnceShown = false
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (animations.hideAnimationIsRunning) return
        if (lifecycle.currentState == Lifecycle.State.RESUMED) pause()

        saveMenuPosition(displayConfigManager.displayConfig.orientation)
        // Stop collectors immediately; the outgoing view may still fade, but is no longer active.
        super.stop()

        // Start the hide animation for the menu
        Log.d(TAG, "Start overlay ${hashCode()} hide animation...")
        val animatedOverlayView = if (animateOverlayView()) screenOverlayView else null
        animations.startHideAnimation(menuBackground, animatedOverlayView) {
            Log.d(TAG, "Hide overlay ${hashCode()} animation ended")

            menuLayout.visibility = View.GONE
            menuBackground.visibility = View.GONE
            screenOverlayView?.visibility = View.GONE

            if (destroyOnceHidden) {
                destroyOnceHidden = false
                destroy()
            }
        }
    }

    final override fun destroy() {
        dismissMenuHelp()
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) stop()

        if (animations.hideAnimationIsRunning) {
            Log.d(TAG, "Hide overlay ${hashCode()} animation is running, delaying destroy...")
            destroyOnceHidden = true
            return
        }

        // Save last user position
        saveMenuPosition(displayConfigManager.displayConfig.orientation)

        animations.cancel()
        layoutCommit?.finish(DiagnosticOutcome.CANCELLED, DiagnosticReason.STALE_SESSION)
        layoutCommit = null
        stopTextSizeObservation?.invoke()
        stopTextSizeObservation = null
        typographyHandler.removeCallbacks(refreshTextSize)
        textSizeController?.release()
        textSizeController = null
        windowManager.safeRemoveView(menuLayout)
        if (!embeddedControls) compactLayout?.let(windowManager::safeRemoveView)
        compactLayout = null; compactParams = null; compactMode = false
        embeddedControls = false
        screenOverlayView?.let { windowManager.safeRemoveView(it) }
        screenOverlayView = null

        resizeController.release()
        super@OverlayMenu.destroy()
    }

    /**
     * Handles the screen orientation changes.
     * It will save the menu position for the previous orientation and load and apply the correct position for the new
     * orientation.
     */
    override fun onOrientationChanged() {
        saveMenuPosition(
            if (displayConfigManager.displayConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) Configuration.ORIENTATION_PORTRAIT
            else Configuration.ORIENTATION_LANDSCAPE
        )
        refreshDisplayLayout(restoreOrientationPosition = true)
    }

    override fun onDisplayConfigurationChanged() = refreshDisplayLayout()

    private fun refreshDisplayLayout(restoreOrientationPosition: Boolean = false) {
        dismissMenuHelp()
        refreshUiContext()
        textSizeController?.apply(context)
        applyButtonsContainerLayout()
        measureCompactMenu()
        resizeController.updateMaximumSize(getWindowMaximumSize(menuBackground))
        if (restoreOrientationPosition) loadMenuPosition(displayConfigManager.displayConfig.orientation)
        else menuLayout.doWhenMeasured {
            updateMenuPosition(Point(menuLayoutParams.x, menuLayoutParams.y), getCurrentMenuSize())
        }

        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            forceWindowResize()
            applyMenuWindowModes(true)
            requestMenuPresentation()

            val overlayView = screenOverlayView ?: return
            if (recreateOverlayViewOnRotation) {
                recreateOverlayViewForRotation(overlayView)
                return
            }

            displayConfigManager.displayConfig.sizePx.let { size ->
                overlayLayoutParams.width = size.x
                overlayLayoutParams.height = size.y
            }
            windowManager.safeUpdateViewLayout(overlayView, overlayLayoutParams)
        }
    }

    /**
     * Recreates the overlay view after a screen rotation.
     * As the Z order is dependant to the addition index in the WindowManager, we need to remove
     * the menu and add it AFTER the new overlay view.
     *
     * @param oldOverlayView the overlay view before the rotation.
     */
    private fun recreateOverlayViewForRotation(oldOverlayView: View) {
        screenOverlayView = onCreateOverlayView()
        overlayLayoutParams = onCreateOverlayViewLayoutParams().apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val previousState = lifecycle.currentState
        lifecycleRegistry.currentState = Lifecycle.State.CREATED

        windowManager.apply {
            safeRemoveView(oldOverlayView)
            safeRemoveView(menuLayout)
            screenOverlayView?.let { overlayView ->
                if (!safeAddView(overlayView, overlayLayoutParams)) {
                    finish()
                    return
                }
            }

            if (!safeAddView(menuLayout, menuLayoutParams)) {
                finish()
                return
            }
        }

        lifecycleRegistry.currentState = previousState

        setOverlayViewVisibility(oldOverlayView.isVisible)
    }

    /**
     * Called when an item (other than move/hide) in the menu have been pressed.
     * @param viewId the pressed view identifier.
     */
    protected open fun onMenuItemClicked(@IdRes viewId: Int): Unit = Unit

    /** Called before the snapshot is built; recorders pause here to exclude help touches. */
    protected open fun onMenuHelpOpening(): Boolean = true

    protected open fun menuHelpNotice(): CharSequence? = null

    protected fun menuHelp(view: View, @StringRes description: Int, @StringRes name: Int = 0): MenuItemHelp =
        MenuItemHelp(
            if (name != 0) context.getString(name) else (view as? TextView)?.text?.takeIf { it.isNotBlank() }
                ?: view.contentDescription ?: "",
            context.getString(description),
        )

    /** Implementations supply the meaning of their own controls; common controls live here. */
    protected open fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
        R.id.btn_move -> menuHelp(view, R.string.menu_help_move, R.string.menu_help_move_name)
        R.id.btn_hide_overlay -> menuHelp(view, R.string.menu_help_visibility,
            if (screenOverlayView?.isVisible == true) R.string.menu_help_hide_name else R.string.menu_help_show_name)
        R.id.btn_back -> menuHelp(view, R.string.menu_help_back, R.string.menu_help_back_name)
        R.id.btn_help -> menuHelp(view, R.string.menu_help_selection_tips, R.string.menu_help_selection_tips_name)
        com.xm.zidonghua.core.ui.R.id.btn_step_edit -> menuHelp(view, R.string.menu_help_step_edit)
        com.xm.zidonghua.core.ui.R.id.btn_step_insert_before -> menuHelp(view, R.string.menu_help_step_before)
        com.xm.zidonghua.core.ui.R.id.btn_step_insert_after -> menuHelp(view, R.string.menu_help_step_after)
        else -> null
    }

    /** Traverse visible branches only, so hidden modes and panels never leak into the explanation. */
    internal fun menuHelpItems(): List<Pair<View, MenuItemHelp>> = buildList {
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE || view.id == R.id.btn_menu_help) return
            menuItemHelp(view)?.let { add(view to it); return }
            if (view is ViewGroup) view.forEach(::visit)
        }
        visit(menuBackground)
    }

    private fun showMenuHelp() {
        if (menuHelpDialog != null || !onMenuHelpOpening()) return
        val inflater = LayoutInflater.from(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, 0, padding, 0)
        }
        menuHelpNotice()?.let { notice ->
            content.addView(TextView(context).apply {
                setTextAppearance(com.xm.zidonghua.core.ui.R.style.AppTheme_TextAppearance_Body)
                text = notice
            })
        }
        menuHelpItems().forEach { (control, help) ->
            val row = inflater.inflate(R.layout.item_overlay_menu_help, content, false)
            row.findViewById<TextView>(R.id.help_name).text = help.name
            row.findViewById<TextView>(R.id.help_description).text = help.description
            row.findViewById<View>(R.id.help_availability).isVisible = !control.isEnabled
            val icon = when (control) {
                is ImageView -> control.drawable
                is MaterialButton -> control.icon
                is ViewGroup -> (0 until control.childCount).map { control.getChildAt(it) }
                    .filterIsInstance<ImageView>().firstOrNull()?.drawable
                else -> null
            }
            row.findViewById<ImageView>(R.id.help_icon).apply {
                setImageDrawable(icon?.constantState?.newDrawable(resources)?.mutate())
                if (icon == null) visibility = View.INVISIBLE
            }
            content.addView(row)
        }
        menuHelpDialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.overlay_menu_help_title)
            .setView(ScrollView(context).apply { addView(content) })
            .setPositiveButton(R.string.overlay_menu_help_close, null)
            .setOnDismissListener { menuHelpDialog = null }
            .create().also { it.showAsOverlay() }
    }

    private fun dismissMenuHelp() {
        menuHelpDialog?.dismiss()
        menuHelpDialog = null
    }

    /**
     * Called when the visibility of the screen overlay have changed.
     * @param isVisible true if it has became visible, false if it became invisible.
     */
    protected open fun onScreenOverlayVisibilityChanged(isVisible: Boolean): Unit = Unit

    /**
     * Get the maximum size the window can take.
     * @param backgroundView the background view.
     */
    protected open fun getWindowMaximumSize(backgroundView: ViewGroup): Size {
        backgroundView.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        return Size(backgroundView.measuredWidth, backgroundView.measuredHeight)
    }

    /**
     * Change the menu view visibility.
     * @param visibility the new visibility to apply.
     */
    protected fun setMenuVisibility(visibility: Int) {
        menuLayout.visibility = visibility
        menuBackground.visibility = visibility
    }

    /**
     * Set the enabled state of a menu item.
     *
     * @param view the view of the menu item to change the state of.
     * @param enabled true to enable the view, false to disable it.
     * @param clickable true to keep the view clickable, false to ignore all clicks on the view. False by default.
     */
    protected fun setMenuItemViewEnabled(view: View, enabled: Boolean, clickable: Boolean = false) {
        view.apply {
            isEnabled = enabled || clickable
            alpha = if (enabled) 1.0f else disabledItemAlpha
        }
    }

    /**
     * Set the visibility of a menu item.
     *
     * @param view the view of the menu item to change the visibility of.
     * @param visible true for visible, false for gone.
     */
    protected fun setMenuItemVisibility(view: View, visible: Boolean) {
        Log.d(TAG, "setMenuItemVisibility for ${hashCode()}, id=${view.id}, visible=$visible")

        setMenuItemsVisibility(mapOf(view to visible))
    }

    /**
     * Set the visibility of several menu items.
     * When changing multiple items visibility, use this method to recompute the window size only once.
     *
     * @param viewState map of the item views to their new visibility
     */
    protected fun setMenuItemsVisibility(viewState: Map<View, Boolean>, helpVisible: Boolean? = null) {
        Log.d(TAG, "setMenuItemVisibility for ${hashCode()}, count=${viewState.size}")

        val states = viewState.toMutableMap()
        if (helpVisible != null && this::buttonsContainer.isInitialized)
            buttonsContainer.findViewById<View>(R.id.btn_menu_help)?.let { states[it] = helpVisible }
        if (states.none { (view, visible) -> view.isVisible != visible }) return
        layoutCommit?.finish(DiagnosticOutcome.SKIPPED)
        val commit = if (this::menuLayout.isInitialized && menuLayout.isAttachedToWindow &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            DiagnosticLog.begin(DiagnosticOperation.OVERLAY_LAYOUT,
                mapOf(DiagnosticMetric.COUNT to states.count { it.value }.toLong()), sampled = false)
        else null
        layoutCommit = commit
        // Apply a state transition as a single layout update, with no intermediate
        // expanded window or disappearing-button animation intercepting touches.
        val container = if (this::buttonsContainer.isInitialized) buttonsContainer else null
        val transition = container?.layoutTransition
        container?.layoutTransition = null
        try {
            states.forEach { (view, visible) -> view.isVisible = visible }
        } finally { container?.layoutTransition = transition }
        if (canResizeWindow()) forceWindowResize()
        if (commit != null) menuLayout.doOnPreDraw {
            // updateViewLayout returning does not mean that the new button layout was drawn.
            if (layoutCommit === commit) {
                commit.finish()
                layoutCommit = null
            }
        }
    }

    /**
     * Animates the provided layout changes.
     * Allow to use the xml property animateLayoutChanges. All changes triggering a window resize should be made using
     * this method.
     *
     * @param layoutChanges the changes triggering a resize.
     */
    protected fun animateLayoutChanges(layoutChanges: () -> Unit) {
        resizeController.animateLayoutChanges(layoutChanges)
    }

    private fun canResizeWindow(): Boolean =
        this::resizeController.isInitialized && !resizeController.isAnimating && !animations.showAnimationIsRunning
                && !animations.hideAnimationIsRunning && menuBackground.width > 0

    protected fun refreshMenuWindowSize() {
        if (!this::menuLayout.isInitialized) return
        menuLayout.post { if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) forceWindowResize() }
    }

    protected fun setMenuTouchable(isTouchable: Boolean) {
        if (!this::menuLayout.isInitialized) return
        val flags = if (isTouchable)
            menuLayoutParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else menuLayoutParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (flags == menuLayoutParams.flags) return
        menuLayoutParams.flags = flags
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED))
            windowManager.safeUpdateViewLayout(menuLayout, menuLayoutParams)
    }

    protected fun getMenuScreenBounds(): android.graphics.Rect {
        val location = IntArray(2)
        menuLayout.getLocationOnScreen(location)
        return android.graphics.Rect(location[0], location[1], location[0] + menuLayout.width, location[1] + menuLayout.height)
    }

    /** Change input routing without hiding/redrawing the full-screen overlay. */
    protected fun setOverlayViewTouchable(isTouchable: Boolean) {
        val view = screenOverlayView ?: return
        val flags = if (isTouchable)
            overlayLayoutParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else overlayLayoutParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (flags == overlayLayoutParams.flags) return
        overlayLayoutParams.flags = flags
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED))
            windowManager.safeUpdateViewLayout(view, overlayLayoutParams)
    }



    private fun forceWindowResize() {
        Log.d(TAG, "Force window resize")
        onNewWindowSize(resizeController.measureMenuSize())
    }

    private fun onNewWindowSize(size: Size) {
        menuLayoutParams.width = if (embeddedControls) maxOf(size.width, compactSize.width) else size.width
        menuLayoutParams.height = if (embeddedControls) maxOf(size.height, compactSize.height) else size.height
        clampMenuPosition(Point(menuLayoutParams.x, menuLayoutParams.y),
            if (compactMode && compactLayout != null) compactSize else size)

        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            Log.d(TAG, "Updating menu window size: ${size.width}/${size.height}")
            windowManager.safeUpdateViewLayout(menuLayout, menuLayoutParams)
        }
    }

    /**
     * Handle the click on the hide overlay button.
     * Toggle the visible state of the overlay view.
     */
    private fun onToggleOverlayVisibilityClicked() {
        if (resizeController.isAnimating) return

        screenOverlayView?.let { view ->
            setOverlayViewVisibility(view.visibility != View.VISIBLE)
        }
    }

    /**
     * Change the overlay view visibility, allowing the user the click on the Activity bellow the overlays.
     * Updates the hide button state, if any.
     *
     * @param isOverlayVisible the new visibility to apply.
     */
    protected fun setOverlayViewVisibility(isOverlayVisible: Boolean) {
        screenOverlayView?.apply {

            Log.d(TAG, "setOverlayViewVisibility for ${this@OverlayMenu.hashCode()} with visibility $isOverlayVisible")

            if (isOverlayVisible) {
                visibility = View.VISIBLE
                hideOverlayButton?.setImageResource(R.drawable.ic_visible_on)
            } else {
                visibility = View.GONE
                hideOverlayButton?.setImageResource(R.drawable.ic_visible_off)
            }
            hideOverlayButton?.contentDescription = context.getString(
                if (isOverlayVisible) R.string.menu_help_hide_name else R.string.menu_help_show_name)

            onScreenOverlayVisibilityChanged(isOverlayVisible)
        }
    }

    /**
     * Called when the user touch the [R.id.btn_move] menu item.
     * Handle the long press and move on this button in order to drag and drop the overlay menu on the screen.
     *
     * @param event the touch event occurring on the menu item.
     *
     * @return true if the event is handled, false if not.
     */
    private fun onMoveTouched(event: MotionEvent) : Boolean {
        if (resizeController.isAnimating) return false

        return moveTouchEventHandler.onTouchEvent(menuLayout, event)
    }

    /** Fresh measurement is required after rotation or a panel/visibility change. */
    private fun updateMenuPosition(position: Point) {
        updateMenuPosition(position, getCurrentMenuSize())
    }

    private fun updateMenuPosition(position: Point, size: Size) {
        clampMenuPosition(position, size)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            if (!embeddedControls && compactMode && compactLayout != null) {
                compactParams?.apply { x = menuLayoutParams.x; y = menuLayoutParams.y }
                windowManager.safeUpdateViewLayout(checkNotNull(compactLayout), compactParams)
            } else windowManager.safeUpdateViewLayout(menuLayout, menuLayoutParams)
            // A drag during startup changes the screen-space region being acknowledged.
            if (!presentation.isCompleted) requestMenuPresentation()
        }
    }

    private fun clampMenuPosition(position: Point, size: Size) {
        val displaySize = displayConfigManager.displayConfig.sizePx
        val safe = displayConfigManager.displayConfig.safeDrawingInsets
        val minX = safe.left.coerceAtMost((displaySize.x - size.width).coerceAtLeast(0))
        // Landscape controls may dock over a status bar, but never over a physical cutout.
        val top = if (displaySize.x > displaySize.y) displayConfigManager.displayConfig.safeInsetTopPx else safe.top
        val minY = top.coerceAtMost((displaySize.y - size.height).coerceAtLeast(0))
        menuLayoutParams.x = position.x.coerceIn(minX, (displaySize.x - safe.right - size.width).coerceAtLeast(minX))
        menuLayoutParams.y = position.y.coerceIn(minY, (displaySize.y - safe.bottom - size.height).coerceAtLeast(minY))
    }

    private fun applyButtonsContainerLayout() {
        val buttons = buttonsContainer as? LinearLayout ?: return
        val size = displayConfigManager.displayConfig.sizePx
        val landscape = size.x > size.y
        buttons.orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        buttons.gravity = if (landscape) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
        buttons.requestLayout()
        menuBackground.requestLayout()
        menuLayout.requestLayout()
    }

    private fun loadMenuPosition(orientation: Int) {
        val target = positionDataSource.loadMenuPosition(orientation) ?: Point(0, 0)
        menuLayout.doWhenMeasured {
            val size = getCurrentMenuSize()
            updateMenuPosition(preferredMenuPosition(target, size), size)
        }
    }

    /** Preview menus can avoid covering the pixels being verified, before the first visible frame. */
    protected open fun preferredMenuPosition(saved: Point, size: Size): Point = saved

    private fun getCurrentMenuSize(): Size {
        if (compactMode && compactLayout != null) return compactSize
        menuBackground.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return Size(menuBackground.measuredWidth, menuBackground.measuredHeight)
    }

    private fun saveMenuPosition(orientation: Int) {
        positionDataSource.saveMenuPosition(
            position = Point(menuLayoutParams.x, menuLayoutParams.y),
            orientation = orientation,
        )
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        super.dump(writer, prefix)
        val contentPrefix = prefix.addDumpTabulationLvl()

        writer.apply {
            append(contentPrefix)
                .append("resumeOnceShown=$resumeOnceShown; ")
                .append("destroyOnceHidden=$destroyOnceHidden; ")
                .println()

            animations.dump(writer, contentPrefix)
            positionDataSource.dump(writer, contentPrefix)
        }
    }
}

/** Tag for logs */
private const val TAG = "OverlayMenu"
