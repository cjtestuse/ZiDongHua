/*
 * Copyright (C) 2024 Kevin Buzeau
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
package com.xm.zidonghua.feature.smart.config.domain

import android.content.Context

import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.ConditionOperator
import com.xm.zidonghua.core.domain.model.EXACT
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.counter.ComparisonOperation
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.utils.getEventConfigPreferences
import com.xm.zidonghua.feature.smart.config.utils.getIntentIsAdvancedConfig
import com.xm.zidonghua.feature.smart.config.utils.getPauseDurationConfig
import com.xm.zidonghua.feature.smart.config.utils.getSwipeDurationConfig

internal class EditionDefaultValues {

    fun eventName(context: Context): String =
        context.getString(R.string.rule_default_name)
    @ConditionOperator fun eventConditionOperator(): Int =
        AND

    fun conditionThreshold(context: Context): Int =
        context.resources.getInteger(R.integer.default_condition_threshold)
    fun conditionDetectionType(): Int =
        EXACT
    fun conditionShouldBeDetected(): Boolean =
        true

    fun clickName(context: Context): String =
        context.getString(R.string.item_click_single_title)
    // Every new click starts as a single tap, regardless of the last saved click.
    fun clickPressDuration(context: Context): Long =
        context.resources.getInteger(R.integer.default_click_press_duration).toLong()
    fun clickPositionType(): Click.PositionType =
        Click.PositionType.USER_SELECTED

    fun swipeName(context: Context): String =
        context.getString(R.string.default_swipe_name)
    fun swipeDuration(context: Context): Long =
        context.getEventConfigPreferences().getSwipeDurationConfig(context)

    fun pauseName(context: Context): String =
        context.getString(R.string.default_pause_name)
    fun pauseDuration(context: Context): Long =
        context.getEventConfigPreferences().getPauseDurationConfig(context)

    fun intentName(context: Context): String =
        context.getString(R.string.default_intent_name)
    fun intentIsAdvanced(context: Context): Boolean =
        context.getEventConfigPreferences().getIntentIsAdvancedConfig(context)

    fun toggleEventName(context: Context): String =
        context.getString(R.string.default_toggle_event_name)
    fun eventToggleType(): ToggleEvent.ToggleType =
        ToggleEvent.ToggleType.ENABLE

    fun changeCounterName(context: Context): String =
        context.getString(R.string.default_change_counter_name)

    fun notificationName(context: Context): String =
        context.getString(R.string.default_notification_name)

    fun systemActionName(context: Context): String =
        context.getString(R.string.default_system_action_name)

    fun runSceneName(context: Context): String = context.getString(R.string.item_run_scene_title)

    fun setTextName(context: Context): String =
        context.getString(R.string.default_set_text_name)

    fun counterComparisonOperation(): ComparisonOperation =
        ComparisonOperation.EQUALS
}
