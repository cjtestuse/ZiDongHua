package com.xm.zidonghua.feature.smart.config.ui.common.model.condition

import android.content.Context
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.feature.smart.config.R

/** Compact explanation; screen results are never read or stored here. */
internal fun ConditionSet.brief(context: Context): String {
    val names = conditions.take(2).joinToString("; ") { condition ->
        when (condition) {
            is TriggerCondition -> condition.name.replace(WHITESPACE, " ").take(48) + ": " +
                condition.toUiTriggerCondition(context, !condition.isComplete()).description
            is ScreenCondition -> {
                val target = if (condition is ScreenCondition.Text) condition.text else condition.name
                target.replace(WHITESPACE, " ").take(48) + " · " + context.getString(
                    if (condition.shouldBeDetected) R.string.item_image_condition_visible else R.string.item_image_condition_not_visible)
            }
        }
    } + if (conditions.size > 2) " +${conditions.size - 2}" else ""
    return if (conditions.size <= 1) names else context.getString(
        if (operator == AND) R.string.unified_all_conditions else R.string.unified_any_condition) + " (${conditions.size}): " + names
}
private val WHITESPACE = Regex("\\s+")
