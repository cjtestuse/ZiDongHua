package com.xm.zidonghua.feature.smart.config.ui.condition

import android.view.View
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.ui.bindings.buttons.DualStateButtonTextConfig
import com.xm.zidonghua.core.ui.bindings.fields.*
import com.xm.zidonghua.core.ui.validation.setRequirementLabel
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeConditionSetCardBinding
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.*
import com.xm.zidonghua.feature.smart.config.ui.event.*

/** The same inline condition surface for rule admission, waiting and branching. */
internal class ConditionSetCard(
    private val binding: IncludeConditionSetCardBinding,
    add: () -> Unit,
    edit: (Int) -> Unit,
    manage: () -> Unit,
    operatorChanged: (Int) -> Unit,
    private val purpose: ConditionPurpose = ConditionPurpose.START,
) {
    private val adapter = EventChildrenCardsAdapter(edit)
    init {
        val context = binding.root.context
        binding.conditionsHeader.conditionsTitle.setText(purpose.title)
        binding.conditionsHeader.buttonAddConditions.setOnClickListener { add() }
        binding.conditionsHeader.buttonManageConditions.setOnClickListener { manage() }
        binding.fieldTriggerConditionsSelector.setAdapter(adapter)
        binding.fieldTriggerConditionsSelector.root.setOnClickListener { manage() }
        binding.fieldEmptyConditionsSelector.apply {
            setTitle(context.getString(purpose.emptyTitle))
            setDescription(context.getString(purpose.emptyDescription))
            setOnClickListener { add() }
        }
        binding.fieldConditionsOperator.apply {
            setTitle(context.getString(R.string.field_operator_title))
            setupDescriptions(listOf(context.getString(R.string.config_conditions_all_desc), context.getString(R.string.config_conditions_any_desc)))
            setButtonConfig(DualStateButtonTextConfig(context.getString(R.string.rule_operator_all),
                context.getString(R.string.rule_operator_any), selectionRequired = true, singleSelection = true))
            setOnCheckedListener { operatorChanged(if (it == 0) AND else OR) }
        }
    }
    fun render(items: List<EventChildrenItem>, operator: Int) {
        binding.conditionsHeader.conditionsTitle.setRequirementLabel(binding.root.context.getString(R.string.product_section_count,
            binding.root.context.getString(purpose.title), items.size), required = purpose.required && items.isEmpty(), optional = !purpose.required)
        val incomplete = purpose.required && items.isEmpty()
        binding.conditionsHeader.conditionsTitle.setTextColor(com.google.android.material.color.MaterialColors.getColor(binding.root,
            if (incomplete) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurface))
        binding.root.strokeColor = com.google.android.material.color.MaterialColors.getColor(binding.root,
            if (incomplete) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOutlineVariant)
        binding.conditionsHeader.buttonManageConditions.text = if (items.size > 3)
            binding.root.context.getString(R.string.product_manage_count, items.size)
            else binding.root.context.getString(com.xm.zidonghua.core.ui.R.string.editor_action_manage)
        binding.conditionsHeader.buttonManageConditions.contentDescription = binding.root.context.getString(R.string.product_manage_count, items.size)
        binding.conditionsHeader.buttonManageConditions.visibility = if(items.isEmpty()) View.GONE else View.VISIBLE
        binding.fieldTriggerConditionsSelector.root.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        binding.fieldEmptyConditionsSelector.root.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.fieldEmptyConditionsSelector.setError(incomplete, required = false)
        binding.conditionOutcome.setText(purpose.outcome)
        binding.conditionOutcome.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        binding.fieldTriggerConditionsSelector.list.visibility = View.VISIBLE
        adapter.submitList(items.configurationPreview())
        val visibility = if (items.size >= 2) View.VISIBLE else View.GONE
        binding.fieldConditionsOperator.root.visibility = visibility
        binding.dividerConditionOperator.visibility = visibility
        binding.fieldConditionsOperator.setChecked(if (operator == AND) 0 else 1)
        binding.fieldConditionsOperator.setDescription(if (operator == AND) 0 else 1)
    }
}

internal fun Condition.toConfigurationItem(context: android.content.Context): EventChildrenItem {
    val ui = toUiCondition(context, inError = !isComplete())
    val description = when (ui) {
        is UiTriggerCondition -> ui.description
        is UiScreenCondition -> context.getString(ui.shouldBeVisibleTextRes) + " · " + ui.thresholdText
    }
    return EventChildrenItem(ui.iconRes, ui.haveError, ui.name, description, id)
}
