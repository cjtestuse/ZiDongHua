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
package com.xm.zidonghua.core.domain.model.event

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.base.interfaces.Completable
import com.xm.zidonghua.core.base.interfaces.Identifiable
import com.xm.zidonghua.core.base.interfaces.Prioritizable
import com.xm.zidonghua.core.base.interfaces.areComplete
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.ConditionOperator
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition

/** A scene rule: shared conditions, ordered actions and execution settings. */
data class RuleEvent(
    override val id: Identifier,
    val scenarioId: Identifier,
    val name: String,
    @param:ConditionOperator val conditionOperator: Int,
    val actions: List<Action> = emptyList(),
    val conditions: List<Condition> = emptyList(),
    val enabledOnStart: Boolean = true,
    override var priority: Int = 0,
    val keepDetecting: Boolean = false,
    val cooldownMs: Long = 0L,
    val repeatCount: Int = 1,
    val isRepeatInfinite: Boolean = false,
    val actionGroupRepetition: ActionGroupRepetition = ActionGroupRepetition(),
    /** Null follows the scene default; true/false explicitly overrides it for this rule. */
    val randomize: Boolean? = null,
): Identifiable, Completable, Prioritizable {

    fun isActionRandomizationEnabled(sceneDefault: Boolean): Boolean = randomize ?: sceneDefault

    fun copyBase(
        id: Identifier = this.id,
        scenarioId: Identifier = this.scenarioId,
        name: String = this.name,
        conditionOperator: Int = this.conditionOperator,
        enabledOnStart: Boolean = this.enabledOnStart,
        actions: List<Action> = this.actions,
        conditions: List<Condition> = this.conditions,
    ): RuleEvent = copy(id = id, scenarioId = scenarioId, name = name, conditionOperator = conditionOperator,
        enabledOnStart = enabledOnStart, actions = actions, conditions = conditions)

    fun supportsDetectedPosition(): Boolean {
        val positive = conditions.filterIsInstance<ScreenCondition>().filter { it.shouldBeDetected }
        return positive.isNotEmpty() && (conditionOperator == AND || positive.size == conditions.size)
    }

    fun isActionCompatible(action: Action): Boolean {
        if (!action.isComplete()) return false
        if (action !is Click || action.positionType == Click.PositionType.USER_SELECTED) return true
        if (!supportsDetectedPosition()) return false
        return conditionOperator != AND || conditions.filterIsInstance<ScreenCondition>()
            .any { it.shouldBeDetected && it.id == action.clickOnConditionId }
    }

    override fun isComplete(): Boolean = name.isNotBlank() && actions.isNotEmpty() && actions.areComplete() &&
        conditions.areComplete() && cooldownMs >= 0 &&
        (isRepeatInfinite || repeatCount in 1..com.xm.zidonghua.core.domain.model.action.MAX_REPEAT_COUNT) &&
        actionGroupRepetition.isComplete() && actions.all(::isActionCompatible)

}
