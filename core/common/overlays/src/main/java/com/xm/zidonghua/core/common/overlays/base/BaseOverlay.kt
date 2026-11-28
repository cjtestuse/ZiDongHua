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
package com.xm.zidonghua.core.common.overlays.base

import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.ui.typography.InterfaceDisplaySettings
import com.xm.zidonghua.core.ui.typography.InterfaceTextSizes

import android.app.Application
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.View

import androidx.annotation.CallSuper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle.State
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelLazy
import androidx.lifecycle.lifecycleScope

import com.xm.zidonghua.core.base.Dumpable
import com.xm.zidonghua.core.base.addDumpTabulationLvl
import com.xm.zidonghua.core.common.overlays.di.OverlayComponent
import com.xm.zidonghua.core.common.overlays.di.OverlayComponentBuilderEntryPoint
import com.xm.zidonghua.core.common.overlays.di.OverlaysEntryPoint
import com.xm.zidonghua.core.common.overlays.di.createHiltViewModelFactory
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.display.di.DisplayEntryPoint

import dagger.hilt.EntryPoints

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import java.io.PrintWriter
import kotlin.time.Duration.Companion.milliseconds

/**
 * Base class for an overlay based ui providing lifecycle management.
 *
 * Initialization starts with the [create] method, which will call the correct implementation methods to creates and
 * show the overlay ui object.
 */
abstract class BaseOverlay internal constructor(
    private val theme: Int? = null,
    private val recreateOnRotation: Boolean = false,
) : Overlay(), Dumpable {

    /** The context for this overlay. */
    override lateinit var context: Context

    /** The metrics of the device screen. */
    protected val displayConfigManager: DisplayConfigManager by lazy {
        EntryPoints.get(context.applicationContext, DisplayEntryPoint::class.java)
            .displayMetrics()
    }

    val overlayManager: OverlayManager by lazy {
        EntryPoints.get(context.applicationContext, OverlaysEntryPoint::class.java)
            .overlayManager()
    }

    val hiltComponent: OverlayComponent by lazy {
        EntryPoints.get(context.applicationContext, OverlayComponentBuilderEntryPoint::class.java)
            .overlayComponentBuilder()
            .overlay(this)
            .build()
    }

    /** The lifecycle of the ui component controlled by this class */
    internal var lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    /** The store for the view models of the [BaseOverlay] implementations. */
    private val modelStore: ViewModelStore by lazy { ViewModelStore() }
    override val viewModelStore: ViewModelStore
        get() = modelStore
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory by lazy {
        ViewModelProvider.AndroidViewModelFactory.getInstance((context.applicationContext as Application))
    }

    /** Job used for debouncing the user interactions. */
    private var debounceUserInteractionJob: Job? = null

    /**
     * Listener called when the overlay shown by the controller is dismissed.
     * Null unless the overlay is shown.
     */
    private var onDestroyListener: (() -> Unit)? = null

    /** True if the overlay should be recreated on next [start] call, false if not. */
    private var shouldBeRecreated: Boolean = false
    private var textSizesAtCreation: InterfaceTextSizes? = null

    /** Refresh typography without rebuilding a persistent recorder or execution menu. */
    protected fun refreshUiContext() {
        context = newOverlayContext(context, null) { displayConfigManager.displayConfig.orientation }
    }

    /** True only while destroying a view for rotation, rather than closing the overlay. */
    protected var isRecreatingView: Boolean = false
        private set

    override fun show() {
        resume()
    }

    override fun hide() {
        stop()
    }

    override fun back() {
        if (!overlayManager.navigateUp(context)) {
            Log.w(TAG, "Overlay ${hashCode()} can't be removed from back stack, destroying manually...")
            destroy()
        }
    }

    /** Complete selection before resuming or rendering the destination underneath it. */
    protected fun backAndThen(action: () -> Unit) {
        overlayManager.runNavigationTransaction {
            back()
            action()
        }
    }

    override fun finish() {
        destroy()
    }

    /**
     * Creates and show the ui object.
     * If the lifecycle doesn't allows it, does nothing.
     *
     * @param appContext the application context.
     * @param dismissListener object notified upon the shown ui dismissing.
     */
    override fun create(appContext: Context, dismissListener: ((Context, Overlay) -> Unit)?) {
        if (lifecycleRegistry.currentState == State.DESTROYED) lifecycleRegistry.currentState = State.INITIALIZED
        if (lifecycleRegistry.currentState != State.INITIALIZED) return

        Log.d(TAG, "create overlay ${hashCode()}")
        if (!this::context.isInitialized) context = appContext
        context = newOverlayContext(appContext, theme) { displayConfigManager.displayConfig.orientation }
        textSizesAtCreation = InterfaceDisplaySettings(context).read()

        dismissListener?.let { listener -> onDestroyListener = { listener(appContext, this@BaseOverlay) } }
        DiagnosticLog.record(DiagnosticEvent.UI_STATE, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
            DiagnosticMetric.PHASE to 0L))
        onCreate()
        lifecycleRegistry.currentState = State.CREATED
    }

    /**
     * Show the ui object.
     * If the lifecycle doesn't allows it, does nothing.
     */
    override fun start() {
        if (lifecycleRegistry.currentState != State.CREATED) return

        // During the orientation change, this overlay was hidden (in CREATED state). As it was not displayed, the
        // recreation of the overlay was delayed to its next start request.
        if (recreateOnRotation && textSizesAtCreation !=
            InterfaceDisplaySettings(context).read()) shouldBeRecreated = true
        if (shouldBeRecreated) {
            recreate()
        }

        Log.d(TAG, "show overlay ${hashCode()}")

        DiagnosticLog.record(DiagnosticEvent.UI_STATE, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
            DiagnosticMetric.PHASE to 1L))
        onStart()
        lifecycleRegistry.currentState = State.STARTED
    }

    override fun resume() {
        if (lifecycleRegistry.currentState == State.CREATED) start()
        if (lifecycleRegistry.currentState != State.STARTED) return

        Log.d(TAG, "resume overlay ${hashCode()}")
        DiagnosticLog.record(DiagnosticEvent.UI_STATE, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
            DiagnosticMetric.PHASE to 2L))
        onResume()
        lifecycleRegistry.currentState = State.RESUMED
    }

    override fun pause() {
        if (lifecycleRegistry.currentState != State.RESUMED) return

        Log.d(TAG, "pause overlay ${hashCode()}")
        lifecycleRegistry.currentState = State.STARTED
        debounceUserInteractionJob?.cancel()
        debounceUserInteractionJob = null
        DiagnosticLog.record(DiagnosticEvent.UI_STATE, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
            DiagnosticMetric.PHASE to 3L))
        onPause()
    }

    /**
     * Hide the ui object.
     * If the lifecycle doesn't allows it, does nothing.
     */
    override fun stop() {
        if (!lifecycleRegistry.currentState.isAtLeast(State.STARTED)) return
        if (lifecycleRegistry.currentState.isAtLeast(State.RESUMED)) pause()

        Log.d(TAG, "hide overlay ${hashCode()}")
        lifecycleRegistry.currentState = State.CREATED
        DiagnosticLog.record(DiagnosticEvent.UI_STATE, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
            DiagnosticMetric.PHASE to 4L))
        onStop()
    }

    /**
     * Dismiss the ui object. If not hidden, hide it first.
     * If the lifecycle doesn't allows it, does nothing.
     */
    @CallSuper
    override fun destroy() {
        if (!lifecycleRegistry.currentState.isAtLeast(State.CREATED)) return
        if (lifecycleRegistry.currentState.isAtLeast(State.STARTED)) stop()

        Log.d(TAG, "destroy overlay ${hashCode()}")

        lifecycleRegistry.currentState = State.DESTROYED
        DiagnosticLog.record(DiagnosticEvent.UI_STATE, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(javaClass),
            DiagnosticMetric.PHASE to 5L))
        onDestroy()

        // Interaction jobs belong to the old view lifecycle, including during recreation.
        debounceUserInteractionJob?.cancel()
        debounceUserInteractionJob = null

        if (!isRecreatingView) {
            onDestroyListener?.invoke()
            onDestroyListener = null

            CoroutineScope(Dispatchers.Main).launch {
                delay(5000.milliseconds)
                modelStore.clear()
                cancel()
            }
        }
    }

    protected fun debounceUserInteraction(userInteraction: () -> Unit) {
        if (debounceUserInteractionJob == null && lifecycleRegistry.currentState == State.RESUMED) {
            debounceUserInteractionJob = lifecycleScope.launch(start = CoroutineStart.LAZY) {
                userInteraction()
                delay(500.milliseconds)
                debounceUserInteractionJob = null
            }
            debounceUserInteractionJob?.start()
        }
    }

    protected fun View.setDebouncedOnClickListener(listener: (view: View) -> Unit) {
        setOnClickListener { view -> debounceUserInteraction {
            DiagnosticLog.traceSync(DiagnosticOperation.UI_ACTION, mapOf(DiagnosticMetric.OWNER to DiagnosticLog.codeOwner(this@BaseOverlay.javaClass),
                DiagnosticMetric.INDEX to view.id.toLong()), sampled = false) { listener(view) }
        } }
    }

    /**
     * Destroy and create the overlay. once again.
     * The [onDestroyListener] will not be called during the process.
     */
    private fun recreate() {
        if (!lifecycleRegistry.currentState.isAtLeast(State.CREATED)) return

        Log.d(TAG, "recreating overlay ${hashCode()}")

        isRecreatingView = true
        try {
            destroy()
        } finally {
            isRecreatingView = false
        }
        shouldBeRecreated = false

        lifecycleRegistry = LifecycleRegistry(this)
        create(context)
    }

    /**
     * Update the overlay orientation.
     *
     * In order to avoid recreating the whole overlay tree on each screen rotation (which can be heavy if the user is
     * deep in it), the following behaviour is applied:
     * - If [recreateOnRotation] is true and the lifecycle at least [Lifecycle.State.STARTED]: the overlay is visible
     * and thus, must be recreated => Destroy and Create the overlay again.
     * - If [recreateOnRotation] is but the lifecycle is below [Lifecycle.State.STARTED]: the overlay is created but
     * hidden => Flag the overlay for recreation and delay it until next show call.
     *
     * In all cases, [onOrientationChanged] will be called to notify this [BaseOverlay] implementation for
     * rotation.
     */
    override fun changeOrientation() {
        Log.d(TAG, "onOrientationChanged for overlay ${hashCode()}")

        onOrientationChanged()
        recreateForDisplayChange()
    }

    override fun changeConfiguration() {
        onDisplayConfigurationChanged()
        recreateForDisplayChange()
    }

    private fun recreateForDisplayChange() {
        if (!recreateOnRotation) return

        shouldBeRecreated = true
        val preRotationLifecycleState = lifecycleRegistry.currentState
        if (preRotationLifecycleState.isAtLeast(State.STARTED)) {
            recreate()
            start()
            if (preRotationLifecycleState == State.RESUMED) resume()
        } else {
            Log.d(TAG, "not visible, delay recreation of overlay ${hashCode()}")
        }
    }

    override fun handleKeyEvent(keyEvent: KeyEvent): Boolean =
        onKeyEvent(keyEvent)

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        val contentPrefix = prefix.addDumpTabulationLvl()

        writer.apply {
            append(prefix).println(this@BaseOverlay.toDumpString())
            append(contentPrefix)
                .append("lifecycle=${lifecycleRegistry.currentState}; ")
                .append("recreateOnRotation=$recreateOnRotation; ")
                .append("shouldBeRecreated=$shouldBeRecreated; ")
                .println()
        }
    }

    /** @return the dump representation of this OverlayController. */
    private fun toDumpString() = "${javaClass.simpleName}@${hashCode()}"
}

inline fun <reified VM : ViewModel, EP : Any> BaseOverlay.viewModels(
    entryPoint: Class<EP>,
    crossinline creator: EP.() -> VM,
): Lazy<VM> =
    ViewModelLazy(
        VM::class,
        { viewModelStore },
        { hiltComponent.createHiltViewModelFactory(entryPoint, creator) },
        { defaultViewModelCreationExtras },
    )

/** Tag for logs. */
private const val TAG = "BaseOverlay"
