package com.xm.zidonghua.core.ui.validation

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import com.google.android.material.textfield.TextInputLayout
import com.xm.zidonghua.core.ui.R

/** Missing mandatory values are visible immediately, including on a newly created configuration. */
private class FieldValidation {
    var label: String = ""
    var reason: CharSequence? = null
    var render: (Boolean) -> Unit = {}
    private var lastDisplay: Pair<Boolean, String?>? = null
    fun updateDisplay() {
        val current = (reason != null) to reason?.toString()
        if (current != lastDisplay) { lastDisplay = current; render(current.first) }
    }
}

data class ConfigurationIssue(val label: String, val reason: CharSequence, val target: View) {
    fun reveal() {
        var parent: View? = target
        while (parent != null) {
            (parent.getTag(R.id.configuration_reveal) as? (() -> Unit))?.invoke()
            parent = parent.parent as? View
        }
        target.post {
            target.requestRectangleOnScreen(Rect(0,0,target.width,target.height), false)
            val input = (target as? TextInputLayout)?.editText ?: target as? EditText
            if (input != null) input.requestFocus() else if (target.isClickable) target.performClick()
        }
    }
}

private fun View.validation() = (getTag(R.id.configuration_validation_state) as? FieldValidation)
    ?: FieldValidation().also { setTag(R.id.configuration_validation_state,it) }

fun View.setConfigurationIssue(label: String, invalid: Boolean, renderError: (Boolean) -> Unit = {}) {
    validation().apply {
        this.label = label
        reason = if (invalid) context.getString(R.string.input_field_error_required) else null
        render = renderError; updateDisplay()
    }
    notifyConfigurationChanged()
}

var TextInputLayout.validationError: CharSequence?
    get() = (getTag(R.id.configuration_validation_state) as? FieldValidation)?.reason ?: error
    set(value) {
        val state = validation()
        state.reason = value?.takeIf { it.isNotBlank() }
        state.render = { show ->
            error = state.reason.takeIf { show }
            if (!show) isErrorEnabled = false
        }
        state.updateDisplay()
        ensureRequirementLabel()
        state.label = configurationFieldLabel(hint)
        notifyConfigurationChanged()
    }

fun View.notifyConfigurationChanged() {
    (rootView.getTag(R.id.configuration_completion_refresh) as? (() -> Unit))?.invoke()
}

fun View.configurationIssues(): List<ConfigurationIssue> = buildList {
    fun collect(view: View) {
        val state = view.getTag(R.id.configuration_validation_state) as? FieldValidation
        state?.updateDisplay()
        if (state?.reason != null && view.eligibleForValidation()) add(ConfigurationIssue(
            state.label.ifBlank { state.reason.toString() }, checkNotNull(state.reason), view))
        else if (view is TextInputLayout && state == null && view.error?.isNotBlank() == true && view.eligibleForValidation())
            add(ConfigurationIssue(view.hint?.toString() ?: view.error.toString(), checkNotNull(view.error), view))
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
    }
    collect(this@configurationIssues)
}

private fun View.eligibleForValidation(): Boolean {
    var ancestor: View? = this
    while (ancestor != null) {
        if (!ancestor.isEnabled || ancestor.visibility != View.VISIBLE && ancestor.getTag(R.id.configuration_reveal) == null) return false
        ancestor = ancestor.parent as? View
    }
    return true
}
