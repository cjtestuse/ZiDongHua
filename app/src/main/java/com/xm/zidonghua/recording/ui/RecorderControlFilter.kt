package com.xm.zidonghua.recording.ui

import com.xm.zidonghua.core.base.gesture.*

/** An overlay button pressed by a second finger is a recorder control, not a game action. */
internal class RecorderControlFilter {
    private val ignored = mutableSetOf<Int>()
    fun reset() { ignored.clear() }
    fun filter(frame: TouchFrame, isControl: (TouchPointer) -> Boolean): TouchFrame? {
        if (frame.maskedAction == 0) reset()
        val changed = frame.pointers.getOrNull(frame.actionIndex) ?: return null
        if (frame.maskedAction in listOf(0, 5) && isControl(changed)) ignored += changed.id
        val pointers = frame.pointers.filterNot { it.id in ignored }
        val action = if (changed.id in ignored) 2 else when (frame.maskedAction) {
            5 -> if (pointers.size == 1) 0 else 5 or (pointers.indexOfFirst { it.id == changed.id } shl 8)
            6 -> if (pointers.size == 1) 1 else 6 or (pointers.indexOfFirst { it.id == changed.id } shl 8)
            else -> frame.maskedAction
        }
        if (frame.maskedAction in listOf(1, 6)) ignored.remove(changed.id)
        if (frame.maskedAction in listOf(1, 3)) reset()
        return frame.copy(action = action, pointers = pointers).takeIf { pointers.isNotEmpty() }
    }
}
