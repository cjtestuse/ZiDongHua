package com.xm.zidonghua.core.ui.utils

import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding

/** One owner applies the safe area; repeated dispatch and rotation never accumulate padding. */
fun View.applySafeDrawingInsets(includeIme: Boolean = false) {
    val initialLeft = paddingLeft
    val initialTop = paddingTop
    val initialRight = paddingRight
    val initialBottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val keyboard = if (includeIme) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
        view.updatePadding(
            left = initialLeft + safe.left,
            top = initialTop + safe.top,
            right = initialRight + safe.right,
            bottom = initialBottom + maxOf(safe.bottom, keyboard),
        )
        WindowInsetsCompat.CONSUMED
    }
    doOnAttach { ViewCompat.requestApplyInsets(it) }
}

/** HUD margins are safe, while the underlying full-screen input/capture coordinates stay unchanged. */
fun View.applySafeDrawingMargins(stableInsets: () -> Insets) {
    val initial = layoutParams as ViewGroup.MarginLayoutParams
    val left = initial.leftMargin
    val top = initial.topMargin
    val right = initial.rightMargin
    val bottom = initial.bottomMargin
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        // NO_LIMITS accessibility windows can omit even maximum bar insets. Keep display-level
        // safe space as a minimum, without moving the full-screen capture/input surface.
        val safe = Insets.max(
            insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()),
            stableInsets(),
        )
        view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            leftMargin = left + safe.left
            topMargin = top + safe.top
            rightMargin = right + safe.right
            bottomMargin = bottom + safe.bottom
        }
        insets
    }
    doOnAttach { ViewCompat.requestApplyInsets(it) }
}
