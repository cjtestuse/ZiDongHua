package com.xm.zidonghua.feature.smart.config.ui.event

import com.xm.zidonghua.core.ui.bindings.dropdown.DropdownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.bindings.dropdown.setSelectedItem
import com.xm.zidonghua.core.ui.databinding.IncludeInputFieldDropdownBinding
import com.xm.zidonghua.feature.smart.config.R

/** Show both the saved override and its effective value; the scene default stays live in the draft. */
internal class RuleRandomizationEditor(
    private val binding: IncludeInputFieldDropdownBinding,
    private val changed: (Boolean?) -> Unit,
) {
    private class Choice(val enabled: Boolean?, title: Int) : DropdownItem(title)
    private val context = binding.root.context
    private var lastDefault: Boolean? = null
    private var choices = emptyList<Choice>()

    fun render(override: Boolean?, sceneDefault: Boolean) {
        if (lastDefault != sceneDefault) {
            lastDefault = sceneDefault
            choices = listOf(
                Choice(null, if (sceneDefault) R.string.rule_randomization_inherit_on else R.string.rule_randomization_inherit_off),
                Choice(true, R.string.rule_randomization_on),
                Choice(false, R.string.rule_randomization_off),
            )
            binding.setItems(choices, { changed(it.enabled) }, context.getString(R.string.input_field_label_anti_detection))
        }
        binding.setSelectedItem(choices.first { it.enabled == override })
        binding.textLayout.helperText = context.getString(R.string.rule_randomization_effect,
            context.getString(if (override ?: sceneDefault) R.string.rule_randomization_summary_on else R.string.rule_randomization_summary_off))
    }
}
