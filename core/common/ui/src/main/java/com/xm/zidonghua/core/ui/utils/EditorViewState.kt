package com.xm.zidonghua.core.ui.utils

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import java.util.IdentityHashMap

/** Includes unfinished input that has not yet become a valid domain value. */
fun View.editableTextSnapshot(): List<String> = buildList {
    fun visit(view: View) {
        if (view is EditText) add(view.text.toString())
        if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
    }
    visit(this@editableTextSnapshot)
}

/** Restore each control's previous state, including controls that were already disabled. */
class EditorInteractionLock {
    private val enabledStates = IdentityHashMap<View, Boolean>()
    fun lock(vararg roots: View) {
        fun visit(view: View) {
            if (enabledStates.containsKey(view)) return
            enabledStates[view] = view.isEnabled
            view.isEnabled = false
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        roots.forEach(::visit)
    }
    fun unlock() {
        enabledStates.forEach { (view, enabled) -> view.isEnabled = enabled }
        enabledStates.clear()
    }
}
