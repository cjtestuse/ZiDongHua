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
package com.xm.zidonghua.core.processing.domain.trying

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario

internal sealed class ScenarioTry {

    internal abstract val scenario: Scenario
    internal abstract val rules: List<RuleEvent>
    internal abstract val counters: List<Counter>

}

internal class ScreenConditionTry(
    override val scenario: Scenario,
    override val counters: List<Counter>,
    val condition: ScreenCondition,
) : ScenarioTry() {

    override val rules: List<RuleEvent> = listOf(getTestImageEvent())

    private fun getTestImageEvent(): RuleEvent {
        val tryEventId = Identifier(databaseId = 1L)
        return RuleEvent(
            id = tryEventId,
            scenarioId = scenario.id,
            name = "Test Event",
            conditionOperator = AND,
            enabledOnStart = true,
            priority = 0,
            conditions = listOf(condition.copyCondition(eventId = tryEventId)),
            actions = listOf(getTestPauseAction(tryEventId)),
            keepDetecting = false,
            cooldownMs = 0L,
            // Preview is live until Back. The normal one-shot rule default would
            // stop after the first hit and clear the visible result immediately.
            isRepeatInfinite = true,
        )
    }

    private fun getTestPauseAction(eventId: Identifier): Pause =
        Pause(
            id = Identifier(databaseId = 1L),
            eventId = eventId,
            name = "Test Pause",
            pauseDuration = 500L,
            priority = 0,
        )
}

internal class ActionTry(
    override val scenario: Scenario,
    override val counters: List<Counter>,
    val action: Action,
) : ScenarioTry() {

    override val rules: List<RuleEvent> = listOf(getTestRule())

    private fun getTestRule(): RuleEvent {
        val tryEventId = Identifier(databaseId = 1L)
        return RuleEvent(
            id = tryEventId,
            scenarioId = scenario.id,
            name = "Test Event",
            conditionOperator = AND,
            enabledOnStart = true,
            conditions = listOf(getTestTriggerCondition(tryEventId)),
            actions = listOf(action, getStopScenarioAction(tryEventId)),
        )
    }

    private fun getStopScenarioAction(eventId: Identifier): ToggleEvent =
        ToggleEvent(
            id = Identifier(databaseId = 1L),
            eventId = eventId,
            name = "Test Stop",
            priority = 0,
            toggleAll = true,
            toggleAllType = ToggleEvent.ToggleType.DISABLE,
        )

    private fun getTestTriggerCondition(eventId: Identifier): TriggerCondition.OnTimerReached =
        TriggerCondition.OnTimerReached(
            id = Identifier(databaseId = 1L),
            eventId = eventId,
            name = "Test timer reached",
            durationMs = 500L,
            restartWhenReached = false,
        )
}
