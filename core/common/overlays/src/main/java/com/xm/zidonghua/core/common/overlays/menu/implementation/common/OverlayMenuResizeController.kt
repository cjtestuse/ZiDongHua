/*
 * Copyright (C) 2023 Kevin Buzeau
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
package com.xm.zidonghua.core.common.overlays.menu.implementation.common

import android.animation.LayoutTransition
import android.util.Log
import android.util.Size
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.core.view.doOnPreDraw

/**
 * Controls the resize of an overlay window.
 *
 * As the root view of an overlay window can't be animated during a resize trigger automatically via the xml attribute
 * animateLayoutChanges, we need to manually handle it.
 * To fix this issue, we use a [maximumSize] for our window, which will be the biggest width and height it can take in
 * all ui states. Before a size transition, the window will be set to this maximum value, allowing the
 * [backgroundViewGroup] and it's content to be correctly animated. Once the auto resize animation is completed, the
 * window size is set back to the size of it's content.
 * For obvious reason, the root view of the window should be transparent, and should only contain one view, the
 * [backgroundViewGroup].
 *
 * @param backgroundViewGroup the view displaying the background of the overlay
 * @param resizedContainer the view originally resized and that triggers the window resizing.
 * @param maximumSize the maximum width and height the window can have between all its states.
 * @param windowResizer called when the window needs to be resized.
 */
internal class OverlayMenuResizeController(
    private val backgroundViewGroup: ViewGroup,
    private val resizedContainer: ViewGroup,
    private var maximumSize: Size,
    private val windowResizer: (size: Size) -> Unit,
) {

    /** True if the window resize animation is running, false if not. */
    var isAnimating: Boolean = false
        private set

    private val runningTransitions: MutableSet<OverlayTransition> = mutableSetOf()
    private var timeout: Runnable? = null

    private fun finishResize() {
        if (!isAnimating) return
        timeout?.let(resizedContainer::removeCallbacks)
        timeout = null
        runningTransitions.clear()
        isAnimating = false
        windowResizer(measureMenuSize())
    }

    /** Monitor the transitions triggered by animateLayoutChanges on the [resizedContainer]. */
    private val transitionListener = object : LayoutTransition.TransitionListener {

        override fun startTransition(
            transition: LayoutTransition?,
            container: ViewGroup?,
            view: View?,
            transitionType: Int
        ) {
            if (view == null) return

            Log.d(TAG, "Layout changes animations start for ${view.id}")
            runningTransitions.add(OverlayTransition(view.id, transitionType))
        }

        override fun endTransition(
            transition: LayoutTransition?,
            container: ViewGroup?,
            view: View?,
            transitionType: Int
        ) {
            if (view == null) return

            Log.d(TAG, "Layout changes animations complete for ${view.id}")
            runningTransitions.remove(OverlayTransition(view.id, transitionType))

            if (runningTransitions.isEmpty()) {
                Log.d(TAG, "All layout changes animations completed")

                // The view resize animation is over, restore the window size to wrap the content.
                finishResize()
            }
        }
    }

    init {
        resizedContainer.layoutTransition?.apply {
            setDuration(150L)
            setAnimateParentHierarchy(false)
            for (type in listOf(LayoutTransition.APPEARING, LayoutTransition.DISAPPEARING,
                LayoutTransition.CHANGE_APPEARING, LayoutTransition.CHANGE_DISAPPEARING)) setStartDelay(type, 0)
            addTransitionListener(transitionListener)
        }
    }

    /**
     * Call this method when doing any view changes that will resize the window.
     * Setup the window size and execute the changes.
     */
    fun animateLayoutChanges(layoutChanges: () -> Unit) {
        if (resizedContainer.layoutTransition == null) {
            layoutChanges()
            windowResizer(measureMenuSize())
            return
        }
        if (isAnimating) {
            Log.d(TAG, "Starting layout changes animations, was already animating...")
            layoutChanges()
            return
        }
        isAnimating = true

        Log.d(TAG, "Starting layout changes animations")

        // Freeze window size to expanded size
        windowResizer(maximumSize)

        // Execute layout changes that will cause a resize
        layoutChanges()
        // No-op changes and disabled animations have no endTransition callback.
        resizedContainer.doOnPreDraw {
            if (runningTransitions.isEmpty() && resizedContainer.layoutTransition?.isRunning != true) finishResize()
        }
        timeout = Runnable { finishResize() }.also { resizedContainer.postDelayed(it, 300L) }
    }

    fun updateMaximumSize(size: Size) {
        maximumSize = size
    }

    /** Release this controller. */
    fun release() {
        timeout?.let(resizedContainer::removeCallbacks)
        timeout = null
        runningTransitions.clear()
        isAnimating = false
        resizedContainer.layoutTransition?.removeTransitionListener(transitionListener)
    }

    fun measureMenuSize(): Size {
        // The preview panel can be taller than the button column. Measure the complete background,
        // including siblings and padding, instead of summing only the buttons' laid-out heights.
        backgroundViewGroup.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return Size(backgroundViewGroup.measuredWidth, backgroundViewGroup.measuredHeight)
    }
}

private data class OverlayTransition(
    val viewId: Int,
    val transitionType: Int,
)

private const val TAG = "OverlayMenuResizeController"
