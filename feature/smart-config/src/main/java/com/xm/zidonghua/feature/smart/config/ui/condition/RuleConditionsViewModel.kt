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
package com.xm.zidonghua.feature.smart.config.ui.condition

import android.content.Context
import androidx.lifecycle.ViewModel

import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.UiCondition
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.toUiCondition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.selection.TriggerConditionTypeChoice
import dagger.hilt.android.qualifiers.ApplicationContext
import com.xm.zidonghua.feature.smart.config.utils.getImageConditionBitmap

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import javax.inject.Inject

class RuleConditionsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val editionRepository: EditionRepository,
    private val bitmapRepository: com.xm.zidonghua.core.bitmaps.BitmapRepository,
) : ViewModel() {

    fun getConditionBitmap(condition: ScreenCondition.Image, onLoaded: (android.graphics.Bitmap?) -> Unit): kotlinx.coroutines.Job =
        getImageConditionBitmap(bitmapRepository, condition, onLoaded)

    val configuredConditions: Flow<List<UiCondition>> = editionRepository.editionState.editedEventConditionsState
        .mapNotNull { state -> state.value?.map { it.toUiCondition(context, inError = !it.isComplete()) } }

    fun moveCondition(condition: Condition, offset: Int) {
        val conditions = editionRepository.editionState.getEditedEventConditions<Condition>()?.toMutableList() ?: return
        val from = conditions.indexOfFirst { it.id == condition.id }
        val to = from + offset
        if (from !in conditions.indices || to !in conditions.indices) return
        conditions.add(to, conditions.removeAt(from))
        editionRepository.updateConditionsOrder(conditions)
    }

    fun isConditionRelatedToClick(condition: Condition): Boolean =
        editionRepository.editionState.getEditedEvent()?.conditionOperator != OR &&
            editionRepository.editionState.getEditedEventActions<Action>()
                ?.any { it is Click && it.clickOnConditionId == condition.id } == true

    fun removeCondition(condition: Condition) {
        val current = editionRepository.editionState.getEditedEventConditions<Condition>()
            ?.firstOrNull { it.id == condition.id } ?: return
        startConditionEdition(current)
        try { removeEditedCondition() } finally { dismissEditedCondition() }
    }

    fun updateThreshold(condition: ScreenCondition, threshold: Int) {
        startConditionEdition(condition)
        editionRepository.updateEditedCondition(condition.copyCondition(threshold = threshold))
        upsertEditedCondition()
        dismissEditedCondition()
    }

    /**
     * Create a new condition with the default values from configuration.
     *
     * @param context the Android Context.
     * @param type the type of condition to create.
     */
    fun createNewTriggerCondition(context: Context, type: TriggerConditionTypeChoice): TriggerCondition =
        when (type) {
            TriggerConditionTypeChoice.OnBroadcastReceived ->
                editionRepository.editedItemsBuilder.createNewOnBroadcastReceived(context)
            TriggerConditionTypeChoice.OnCounterReached ->
                editionRepository.editedItemsBuilder.createNewOnCounterReached(context)
            TriggerConditionTypeChoice.OnTimerReached ->
                editionRepository.editedItemsBuilder.createNewOnTimerReached(context)
        }

    fun startConditionEdition(condition: Condition) = editionRepository.startConditionEdition(condition)

    /** Insert/update a new condition to the event. */
    fun upsertEditedCondition() =
        editionRepository.upsertEditedCondition()

    /** Remove a condition from the event. */
    fun removeEditedCondition() =
        editionRepository.deleteEditedCondition()

    /** Drop all changes made to the currently edited event. */
    fun dismissEditedCondition() = editionRepository.stopConditionEdition()

}
