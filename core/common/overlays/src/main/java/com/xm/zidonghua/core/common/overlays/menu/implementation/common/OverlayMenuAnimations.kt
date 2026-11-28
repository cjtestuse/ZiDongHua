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
package com.xm.zidonghua.core.common.overlays.menu.implementation.common

import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import com.xm.zidonghua.core.base.Dumpable
import java.io.PrintWriter

/** Cancellable fades. Only the latest transition may complete a menu lifecycle change. */
internal class OverlayMenuAnimations : Dumpable {
    var showAnimationIsRunning = false
        private set
    var hideAnimationIsRunning = false
        private set

    private var generation = 0
    private var animatedView: View? = null
    private var animatedOverlay: View? = null
    private var timeout: Runnable? = null

    fun startShowAnimation(view: View, overlayView: View? = null, onAnimationEnded: () -> Unit) {
        if (showAnimationIsRunning) return
        animate(view, overlayView, true, onAnimationEnded)
    }

    fun startHideAnimation(view: View, overlayView: View? = null, onAnimationEnded: () -> Unit) {
        if (hideAnimationIsRunning) return
        animate(view, overlayView, false, onAnimationEnded)
    }

    private fun animate(view: View, overlayView: View?, showing: Boolean, onAnimationEnded: () -> Unit) {
        val interrupted = showAnimationIsRunning || hideAnimationIsRunning
        cancel()
        val token = generation
        val overlay = (overlayView as? ViewGroup)?.takeIf { it.childCount == 1 }?.getChildAt(0)
        animatedView = view
        animatedOverlay = overlay
        showAnimationIsRunning = showing
        hideAnimationIsRunning = !showing
        val target = if (showing) 1f else 0f
        if (!interrupted && showing) {
            view.alpha = 0f
            overlay?.alpha = 0f
        }
        val duration = if (showing) 200L else 150L
        val easing = if (showing) PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
            else PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
        var completed = false
        val finish = Runnable {
            if (token == generation && !completed) {
                completed = true
                timeout?.let(view::removeCallbacks)
                timeout = null
                view.alpha = target
                overlay?.alpha = target
                showAnimationIsRunning = false
                hideAnimationIsRunning = false
                onAnimationEnded()
            }
        }
        // A detached window or disabled animator must not block navigation for a second.
        timeout = finish
        view.postDelayed(finish, duration + 100L)
        overlay?.animate()?.alpha(target)?.setDuration(duration)?.setInterpolator(easing)?.start()
        view.animate().alpha(target).setDuration(duration).setInterpolator(easing)
            .withEndAction(finish).start()
    }

    fun cancel() {
        generation++
        timeout?.let { animatedView?.removeCallbacks(it) }
        timeout = null
        animatedView?.animate()?.withEndAction(null)?.cancel()
        animatedOverlay?.animate()?.cancel()
        animatedView = null
        animatedOverlay = null
        showAnimationIsRunning = false
        hideAnimationIsRunning = false
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        writer.append(prefix).println("showIsRunning=$showAnimationIsRunning; hideIsRunning=$hideAnimationIsRunning;")
    }
}
