package com.xm.zidonghua.core.ui.validation

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import com.google.android.material.textfield.TextInputLayout
import com.xm.zidonghua.core.ui.R

private data class RequirementLabel(val base: String, val rendered: String, val required: Boolean, val optional: Boolean)

/** Section and selector labels only mark a requirement while its value is missing. */
fun TextView.setRequirementLabel(label: CharSequence, required: Boolean, optional: Boolean = false) {
    val marked = requirementLabel(label, required, optional)
    setTag(R.id.configuration_requirement_label, RequirementLabel(label.toString(), marked.toString(), required, optional))
    if (text.toString() != marked.toString()) text = marked
}

fun TextInputLayout.setRequiredField(required: Boolean, optional: Boolean = false) {
    val previous = getTag(R.id.configuration_requirement_label) as? RequirementLabel
    val base = if (hint?.toString() == previous?.rendered) previous?.base.orEmpty() else hint?.toString().orEmpty()
    val missing = required && validationError != null && editText?.text?.isBlank() != false
    val marked = requirementLabel(base, missing, optional)
    setTag(R.id.configuration_requirement_label, RequirementLabel(base, marked.toString(), required, optional))
    if (hint?.toString() != marked.toString()) hint = marked
}

/** Validators for mandatory values opt in automatically; an explicit optional declaration wins. */
internal fun TextInputLayout.ensureRequirementLabel() {
    val previous = getTag(R.id.configuration_requirement_label) as? RequirementLabel
    setRequiredField(previous?.required ?: true, previous?.optional ?: false)
}

fun android.view.View.configurationFieldLabel(fallback: CharSequence?): String {
    val previous = getTag(R.id.configuration_requirement_label) as? RequirementLabel
    return if (fallback?.toString() == previous?.rendered) previous?.base.orEmpty() else fallback?.toString().orEmpty()
}

private fun android.view.View.requirementLabel(base: CharSequence, required: Boolean, optional: Boolean): CharSequence {
    if (base.isEmpty() || !required && !optional) return base
    val suffix = context.getString(if (required) R.string.field_requirement_required else R.string.field_requirement_optional)
    val label = SpannableStringBuilder(base).append(" · ")
    val start = label.length
    label.append(suffix)
    label.setSpan(ForegroundColorSpan(MaterialColors.getColor(this,
        if (required) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurfaceVariant)),
        start, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return label
}
