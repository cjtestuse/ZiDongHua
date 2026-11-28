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
package com.xm.zidonghua.core.processing.tests.processor

import android.graphics.Bitmap
import android.graphics.Point

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.data.processor.ConditionsResults
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult


internal data class TestScenario(
    val scenario: Scenario,
    val rules: List<RuleEvent>,
    val triggerEvents: List<RuleEvent>,
    val counters: List<Counter> = emptyList(),
)

internal data class TestImageCondition(
    val imageCondition: ScreenCondition.Image,
    val mockedBitmap: Bitmap,
)

internal data class TestEventToggle(
    val targetId: Identifier,
    val toggleType: ToggleEvent.ToggleType,
)

internal fun TestImageCondition.expectedResult(detected: Boolean) = ProcessedConditionResult.Screen(
    isFulfilled = detected == imageCondition.shouldBeDetected,
    haveBeenDetected = detected,
    condition = imageCondition,
    position = Point(0, 0),
    confidenceRate = 0.0,
    size = Point(0, 0),
)

internal fun RuleEvent.expectedResult(detected: Boolean): List<ProcessedConditionResult.Trigger> =
    ConditionsResults().apply {
        addResult(
            conditionId = id.databaseId,
            result = ProcessedConditionResult.Trigger(isFulfilled = detected, condition = conditions.filterIsInstance<com.xm.zidonghua.core.domain.model.condition.TriggerCondition>().first()))
    }.getAllTriggerConditionsResults()