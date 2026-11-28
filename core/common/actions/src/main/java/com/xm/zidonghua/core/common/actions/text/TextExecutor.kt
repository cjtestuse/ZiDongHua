/*
 * Copyright (C) 2025 Kevin Buzeau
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
package com.xm.zidonghua.core.common.actions.text

import com.xm.zidonghua.core.base.diagnostics.*
import android.accessibilityservice.AccessibilityService
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.xm.zidonghua.core.base.extensions.withTemporaryText
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class TextExecutor @Inject constructor() {

    fun writeText(service: AccessibilityService, text: String, validateInput: Boolean): Boolean = DiagnosticLog.traceSync(DiagnosticOperation.TEXT_INPUT, sampled = true) { diagnostic ->
        // The target editor can be recreated while a debug/recording overlay stays
        // attached. Do not act on a cached node from the previous window instance.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.clearCache()
        // Find the view to write on
        val focusedItem = service.findTextInputNode() ?: let {
            Log.d(TAG, "Cannot write text, no focused item found")
            diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.NO_FOCUSED_EDITOR)
            return@traceSync false
        }

        // Write the text, if not successful, try to paste it
        if (!focusedItem.writeText(text)) {
            diagnostic.phase(DiagnosticPhase.EXECUTING)
            DiagnosticLog.record(DiagnosticEvent.OPERATION_PHASE, DiagnosticLog.context.metrics() + mapOf(
                DiagnosticMetric.OPERATION to DiagnosticOperation.TEXT_INPUT.code, DiagnosticMetric.REASON to DiagnosticReason.CLIPBOARD_FALLBACK.code))
            if (!focusedItem.pasteText(service, text)) {
                Log.d(TAG, "Cannot write text, focused item can't be written on")
                diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.TEXT_WRITE_REJECTED)
                return@traceSync false
            }
        }

        // Nothing to validate? We can stop here
        if (validateInput && !focusedItem.validateInput()) {
            Log.d(TAG, "Cannot validate text input, focused item can't be validated")
            diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.TEXT_COMMIT_REJECTED)
            return@traceSync false
        }
        return@traceSync true
    }
}

private fun AccessibilityService.findTextInputNode(): AccessibilityNodeInfo? {
    findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.findTextInputNode()?.let { return it }
    // A debug panel or IME can become the active accessibility window. The target
    // application's focused editor still exists; do not try to paste into the panel.
    return windows.asSequence()
        .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        .mapNotNull { it.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.findTextInputNode() }
        .firstOrNull { it.isVisibleToUser }
}

private fun AccessibilityNodeInfo.findTextInputNode(): AccessibilityNodeInfo? {
    val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
    stack.add(this to 0)

    while (stack.isNotEmpty()) {
        // Process next node in stack
        val (node, depth) = stack.removeLast()

        // Check if it is the focused node
        if (node.isFocused && node.isEditable) return node
        if (depth >= FOCUS_FINDER_MAX_DEPTH) continue

        // Push children onto the stack
        for (i in node.childCount - 1 downTo 0) {
            node.getChild(i)?.let { child ->
                stack.add(child to (depth + 1))
            }
        }
    }

    Log.d(TAG, "Can't find focusable view for input within children.")
    return null
}

private fun AccessibilityNodeInfo.writeText(textToWrite: String): Boolean =
    performAction(
        AccessibilityNodeInfo.ACTION_SET_TEXT,
        Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToWrite)
        }
    )

private fun AccessibilityNodeInfo.pasteText(service: AccessibilityService, text: String): Boolean {
    val clipboard = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return false

    return clipboard.withTemporaryText(text) { performAction(AccessibilityNodeInfo.ACTION_PASTE) }
}

private fun AccessibilityNodeInfo.validateInput(): Boolean {
    // Recent API just need to request ENTER
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false

    // Check if validation is supported by the view
    val actionImeEnter = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER
    if (!actionList.contains(actionImeEnter)) return false

    return performAction(actionImeEnter.id)
}

private const val FOCUS_FINDER_MAX_DEPTH = 10
private const val TAG = "TextExecutor"
