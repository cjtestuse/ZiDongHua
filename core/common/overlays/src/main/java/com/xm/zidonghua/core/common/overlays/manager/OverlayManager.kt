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
package com.xm.zidonghua.core.common.overlays.manager

import com.xm.zidonghua.core.base.diagnostics.*
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle

import com.xm.zidonghua.core.base.Dumpable
import com.xm.zidonghua.core.base.addDumpTabulationLvl
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.common.overlays.base.Overlay
import com.xm.zidonghua.core.common.overlays.manager.navigation.OverlayNavigationRequest
import com.xm.zidonghua.core.common.overlays.manager.navigation.OverlayNavigationRequestStack

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

import java.io.PrintWriter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the overlays navigation and backstack.
 * Can be seen as the equivalent of the Android FragmentManager, but for [Overlay].
 */
@Singleton
class OverlayManager @Inject internal constructor(
    private val displayConfigManager: DisplayConfigManager,
): Dumpable {

    companion object {
        /** The type of window used for the overlays. */
        const val OVERLAY_WINDOW_TYPE: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY

        fun AlertDialog.showAsOverlay() {
            window?.setType(OVERLAY_WINDOW_TYPE)
            show()
        }
    }

    /** The listener upon screen rotation. */
    private val orientationListener: (Context) -> Unit = { onOrientationChanged() }
    private val uiConfigurationListener: (Context) -> Unit = {
        overlayBackStack.forEach { it.changeConfiguration() }
    }

    /** Contains all overlays, from root to top visible overlay. */
    private val overlayBackStack: LifoStack<Overlay> = LifoStack()
    /** The stack containing the navigation requests. */
    private val overlayNavigationRequestStack = OverlayNavigationRequestStack()
    /**
     * Keep track of all overlay lifecycle state in the back stack when required.
     * Useful when you need to save the state of the ui, change it and then restore its previous state.
     */
    private val lifecyclesRegistry = LifecycleStatesRegistry()

    /** Tells if we are currently executing navigation requests. */
    private var isNavigating: MutableStateFlow<OverlayNavigationRequest?> = MutableStateFlow(null)
    /** Notifies the caller of [navigateUpToRoot] once the all overlays above the root are destroyed. */
    private var navigateUpToRootCompletionListener: (() -> Unit)? = null
    private var navigationTransactionDepth = 0

    /** Pop a choice and open its destination without briefly resuming their shared parent. */
    fun runNavigationTransaction(navigation: () -> Unit) {
        navigationTransactionDepth++
        try {
            navigation()
        } finally {
            navigationTransactionDepth--
            if (navigationTransactionDepth == 0 && isNavigating.value == null) onNavigationCompleted()
        }
    }

    /** The tells if the stack is hidden by [hideAll]. */
    private val _isStackHidden: MutableStateFlow<Boolean> = MutableStateFlow(false)
    val isStackHidden: StateFlow<Boolean> = _isStackHidden

    /** @return the top of the overlay back stack. */
    fun getBackStackTop(): Overlay? =
        overlayBackStack.top

    /** Display the provided overlay and pause the current one, if any. */
    fun navigateTo(context: Context, newOverlay: Overlay, hideCurrent: Boolean = false) {
        Log.d(
            TAG, "Pushing NavigateTo request: HideCurrent=$hideCurrent, Overlay=${newOverlay.hashCode()}" +
                    ", currently navigating: ${isNavigating.value}")

        overlayNavigationRequestStack.push(OverlayNavigationRequest.NavigateTo(newOverlay, hideCurrent))
        if (isNavigating.value == null) executeNextNavigationRequest(context)
    }

    /** Destroys the currently shown overlay. */
    fun navigateUp(context: Context): Boolean {
        if (overlayBackStack.isEmpty()) return false
        Log.d(TAG, "Pushing NavigateUp request, currently navigating: ${isNavigating.value}")

        overlayNavigationRequestStack.push(OverlayNavigationRequest.NavigateUp)
        if (isNavigating.value == null) executeNextNavigationRequest(context)
        return true
    }

    /** Destroys all overlays in the backstack except the root one. */
    fun navigateUpToRoot(context: Context, completionListener: (() -> Unit)? = null) {
        if (overlayBackStack.size <= 1) {
            completionListener?.invoke()
            return
        }

        navigateUpToRootCompletionListener = completionListener
        var navigateUpCount = overlayNavigationRequestStack.toList().fold(overlayBackStack.size - 1) { acc, overlayNavigationRequest ->
            acc + if (overlayNavigationRequest is OverlayNavigationRequest.NavigateTo) 1 else -1
        }
        when (isNavigating.value) {
            is OverlayNavigationRequest.NavigateTo -> navigateUpCount+= 1
            is OverlayNavigationRequest.NavigateUp -> navigateUpCount-= 1
            else -> Unit
        }
        Log.d(TAG, "Navigating to root, pushing $navigateUpCount NavigateUp requests, currently navigating: ${isNavigating.value}")

        repeat(navigateUpCount) {
            overlayNavigationRequestStack.push(OverlayNavigationRequest.NavigateUp)
        }
        if (isNavigating.value  == null) executeNextNavigationRequest(context)
    }

    /** Destroys all overlays on the back stack. */
    fun closeAll(context: Context) {
        if (overlayBackStack.isEmpty()) return

        Log.d(TAG, "Close all overlays (${overlayBackStack.size}, currently navigating: ${isNavigating.value}")

        overlayNavigationRequestStack.clear()
        lifecyclesRegistry.clearStates()
        repeat(overlayBackStack.size) {
            overlayNavigationRequestStack.push(OverlayNavigationRequest.NavigateUp)
        }
        if (isNavigating.value == null) executeNextNavigationRequest(context)

        // Once everything is closed, reset the stack hidden state
        _isStackHidden.value = false
    }

    /** Propagate the provided touch event to the focused overlay, if any. */
    fun propagateKeyEvent(event: KeyEvent): Boolean {
        Log.d(TAG, "Propagating key event")

        return overlayBackStack.top?.handleKeyEvent(event)
            ?: false
    }

    /**
     * Hide all overlays on the backstack.
     * Their lifecycles will be saved, and can be restored using [restoreVisibility].
     */
    fun hideAll() {
        if (isOverlayStackHidden()) return

        Log.d(TAG, "Hide all overlays from the stack")

        // Save the overlays states to restore them when restoreAll is called
        lifecyclesRegistry.saveStates(overlayBackStack.toList())
        // Hide from top to bottom of the stack
        overlayBackStack.forEachReversed { it.hide() }

        _isStackHidden.update { true }
    }

    /**
     * Restore the states of all overlays on the backstack.
     * The states must have been saved using [hideAll].
     */
    fun restoreVisibility() {
        if (!isOverlayStackHidden()) return

        val overlayStates = lifecyclesRegistry.restoreStates()
        if (overlayBackStack.isEmpty() || overlayStates.isEmpty()) return

        Log.d(TAG, "Restore overlays visibility")

        // Restore from bottom to top
        overlayBackStack.forEach { overlay ->
            overlayStates[overlay]?.let { state ->
                Log.d(TAG, "Restoring ${overlay.hashCode()} state to $state")

                when (state) {
                    Lifecycle.State.STARTED -> overlay.start()
                    Lifecycle.State.RESUMED -> overlay.resume()
                    else -> Unit
                }

            } ?: Log.w(TAG, "State for overlay ${overlay.hashCode()} not found, can't restore state")
        }

        _isStackHidden.update { false }
    }

    /** @return true if the overlay stack has been hidden via [hideAll], false if not. */
    fun isOverlayStackHidden(): Boolean = _isStackHidden.value


    private fun executeNextNavigationRequest(context: Context) = DiagnosticLog.traceSync(DiagnosticOperation.OVERLAY_NAVIGATION, mapOf(DiagnosticMetric.COUNT to overlayBackStack.size.toLong()), sampled = false) { diagnostic ->
        val request = if (overlayNavigationRequestStack.isNotEmpty()) overlayNavigationRequestStack.pop() else null
        isNavigating.value = request
        Log.d(TAG, "Executing next navigation request $request")

        when (request) {
            is OverlayNavigationRequest.NavigateTo -> executeNavigateTo(context, request)
            OverlayNavigationRequest.NavigateUp -> executeNavigateUp()
            null -> onNavigationCompleted()
        }

        Unit
}

    private fun executeNavigateTo(context: Context, request: OverlayNavigationRequest.NavigateTo) {
        // Get the current top overlay
        val currentOverlay: Overlay? =
            if (overlayBackStack.isEmpty()) {
                // First item ? Start listening for orientation.
                displayConfigManager.addOrientationListener(orientationListener)
                displayConfigManager.addUiConfigurationListener(uiConfigurationListener)
                null
            } else {
                overlayBackStack.peek()
            }

        // Create the new one and add it to the stack
        request.overlay.create(
            appContext = context,
            dismissListener = ::onOverlayDismissed,
        )

        // Update current lifecycle
        currentOverlay?.apply {
            pause()
            if (request.hideCurrent) stop()
        }

        if (isOverlayStackHidden()) {
            Log.d(TAG, "Stack is hidden, stay in created state")
            lifecyclesRegistry.saveNewOverlayState(request.overlay, Lifecycle.State.RESUMED)
        } else {
            request.overlay.start()
        }

        overlayBackStack.push(request.overlay)

        executeNextNavigationRequest(context)
    }

    private fun executeNavigateUp() {
        if (overlayBackStack.isEmpty()) return

        overlayBackStack.peek().apply {
            pause()
            stop()
            destroy()
        }
    }

    private fun onOverlayDismissed(context: Context, overlay: Overlay) {
        Log.d(TAG, "Overlay dismissed ${overlay.hashCode()}")

        // Remove the dismissed overlay from the stack now that we are sure it is destroyed.
        overlayBackStack.pop()

        // If there is no more overlays, no need to keep track of the orientation
        if (overlayBackStack.isEmpty()) {
            displayConfigManager.removeOrientationListener(orientationListener)
            displayConfigManager.removeUiConfigurationListener(uiConfigurationListener)
        }

        executeNextNavigationRequest(context)
    }

    private fun onNavigationCompleted() {
        if (navigationTransactionDepth > 0) return
        // If there is no more navigation requests, resume the top overlay
        if (overlayBackStack.isNotEmpty()) {
            // If the overlay stack was requested hidden, do nothing
            if (!isOverlayStackHidden()) {
                Log.d(TAG, "No more pending request, resume stack top overlay")
                overlayBackStack.peek().resume()
            } else {
                Log.d(TAG, "No more pending request, but stack is hidden, delaying resume...")
            }

            navigateUpToRootCompletionListener?.invoke()
            navigateUpToRootCompletionListener = null
        }

        isNavigating.value = null
    }

    private fun onOrientationChanged() {
        overlayBackStack.forEach { it.changeOrientation() }
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        val contentPrefix = prefix.addDumpTabulationLvl()
        val itemPrefix = contentPrefix.addDumpTabulationLvl()

        writer.apply {
            append(prefix).println("* OverlayManager:")

            overlayNavigationRequestStack.dump(this, contentPrefix)

            append(contentPrefix).println("- BackStack:")
            overlayBackStack.forEach { overlay -> (overlay as BaseOverlay).dump(this, itemPrefix) }
        }
    }
}

/** Tag for logs. */
private const val TAG = "OverlayManager"
