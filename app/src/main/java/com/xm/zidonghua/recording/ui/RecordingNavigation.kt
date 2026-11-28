/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.recording.ui

import android.graphics.Point
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.core.graphics.Insets
import com.xm.zidonghua.core.domain.model.action.SystemAction.Type as SystemActionType
import com.xm.zidonghua.core.ui.views.gesturerecord.RecordedGesture
import kotlin.math.abs

/** Classifies gestures in Android's navigation regions; scrolling inside an app remains a swipe. */
internal fun RecordedGesture.navigationAction(
    screenSize: Point,
    gestureInsets: Insets,
    navigationInsets: Insets,
    heldAtEndMs: Long,
    minimumTravelPx: Float,
): SystemActionType? {
    return when (this) {
        is RecordedGesture.Touch -> {
            val stroke = gesture.strokes.singleOrNull() ?: return null
            val from = stroke.points.first(); val to = stroke.points.last()
            RecordedGesture.Swipe(android.graphics.PointF(from.x, from.y), android.graphics.PointF(to.x, to.y), startTimeMs, endTimeMs)
                .navigationAction(screenSize, gestureInsets, navigationInsets, heldAtEndMs, minimumTravelPx)
        }
        is RecordedGesture.Click -> {
            // Three-button navigation uses a tappable bar and has no left/right back gesture regions.
            if (gestureInsets.left > 0 || gestureInsets.right > 0) return null
            val fraction = when {
                navigationInsets.bottom > 0 && position.y >= screenSize.y - navigationInsets.bottom -> position.x / screenSize.x
                navigationInsets.right > 0 && position.x >= screenSize.x - navigationInsets.right -> position.y / screenSize.y
                navigationInsets.left > 0 && position.x <= navigationInsets.left -> position.y / screenSize.y
                else -> return null
            }
            when {
                fraction < 1f / 3f -> SystemActionType.BACK
                fraction > 2f / 3f -> SystemActionType.RECENT_APPS
                else -> SystemActionType.HOME
            }
        }
        is RecordedGesture.Swipe -> {
            val dx = to.x - from.x
            val dy = to.y - from.y
            when {
                gestureInsets.bottom > 0 && from.y >= screenSize.y - gestureInsets.bottom &&
                    -dy >= minimumTravelPx && -dy > abs(dx) ->
                    if (heldAtEndMs >= NAVIGATION_HOLD_MS) SystemActionType.RECENT_APPS else SystemActionType.HOME
                gestureInsets.left > 0 && from.x <= gestureInsets.left &&
                    dx >= minimumTravelPx && dx > abs(dy) -> SystemActionType.BACK
                gestureInsets.right > 0 && from.x >= screenSize.x - gestureInsets.right &&
                    -dx >= minimumTravelPx && -dx > abs(dy) -> SystemActionType.BACK
                else -> null
            }
        }
    }
}

private const val NAVIGATION_HOLD_MS = 180L

/** Observe physical navigation keys without consuming or reinjecting either half of the key pair. */
internal class RecordingNavigationKeys {
    private var downKey: Int? = null

    fun reset() { downKey = null }

    fun onKeyEvent(event: KeyEvent, canRecord: Boolean, onNavigation: (SystemActionType) -> Unit): Boolean {
        // Global actions inject virtual keys. They must not appear as another recorded user action.
        if (event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD) return false
        val navigation = when (event.keyCode) {
            KeyEvent.KEYCODE_BACK -> SystemActionType.BACK
            KeyEvent.KEYCODE_HOME -> SystemActionType.HOME
            KeyEvent.KEYCODE_APP_SWITCH -> SystemActionType.RECENT_APPS
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && canRecord) downKey = event.keyCode
        if (event.action == KeyEvent.ACTION_UP && downKey == event.keyCode) {
            downKey = null
            if (!event.isCanceled && canRecord) onNavigation(navigation)
        }
        return false
    }
}

internal fun SystemActionType.getAddedMessageRes(): Int = when (this) {
    SystemActionType.BACK -> com.xm.zidonghua.R.string.message_recording_recorder_added_back
    SystemActionType.HOME -> com.xm.zidonghua.R.string.message_recording_recorder_added_home
    SystemActionType.RECENT_APPS -> com.xm.zidonghua.R.string.message_recording_recorder_added_recents
}
