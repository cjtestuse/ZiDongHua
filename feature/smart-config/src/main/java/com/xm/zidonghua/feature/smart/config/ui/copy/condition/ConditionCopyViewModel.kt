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
package com.xm.zidonghua.feature.smart.config.ui.copy.condition

import android.content.Context
import android.graphics.Bitmap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.GetScreenConditionsForCopyUseCase
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.GetTriggerConditionsForCopyUseCase
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.model.ConditionsForCopy
import com.xm.zidonghua.feature.smart.config.domain.usecase.copy.unreachable.IsConditionRelatedToUnreachableItemUseCase
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.toUiScreenCondition
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.toUiTriggerCondition
import com.xm.zidonghua.feature.smart.config.ui.copy.fix.eventchildren.FixEventChildrenCopyDialog
import com.xm.zidonghua.feature.smart.config.utils.getImageConditionBitmap

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import kotlin.collections.forEach
import kotlin.collections.mapNotNull
import kotlin.collections.plus

/** View model for the [ConditionCopyDialog]. */
class ConditionCopyViewModel @Inject constructor(
    @ApplicationContext context: Context,
    getScreenConditionsForCopyUseCase: GetScreenConditionsForCopyUseCase,
    getTriggerConditionsForCopyUseCase: GetTriggerConditionsForCopyUseCase,
    private val isConditionRelatedToUnreachableItemUseCase: IsConditionRelatedToUnreachableItemUseCase,
    private val editionRepository: EditionRepository,
    private val bitmapRepository: BitmapRepository,
) : ViewModel() {

    private val requestTriggerConditions: MutableStateFlow<Int?> = MutableStateFlow(null)

    /** The currently searched action name. Null if none is. */
    private val searchQuery = MutableStateFlow<String?>(null)
    private val checkedForCopy: MutableStateFlow<Map<Identifier, ConditionWithIndex>> = MutableStateFlow(emptyMap())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val conditionsToCopy: Flow<ConditionsForCopy<out Condition>> = requestTriggerConditions
        .flatMapLatest { isRequestingTriggerConditions ->
            if (isRequestingTriggerConditions == 2) getScreenConditionsForCopyUseCase().combine(getTriggerConditionsForCopyUseCase()) { screen, trigger ->
                ConditionsForCopy<Condition>(screen.thisEvent + trigger.thisEvent,
                    screen.thisScenario + trigger.thisScenario, screen.otherScenario + trigger.otherScenario)
            }
            else if (isRequestingTriggerConditions == 1) getTriggerConditionsForCopyUseCase()
            else getScreenConditionsForCopyUseCase()
        }

    private val allCopyItems: Flow<ConditionCopyUiState> =
        combine(conditionsToCopy, checkedForCopy) { conditions, checked ->
            ConditionCopyUiState(
                items = buildList {
                    if (conditions.thisEvent.isNotEmpty()) {
                        add(ConditionCopyItem.HeaderItem(R.string.list_header_copy_conditions_this))
                        addAll(conditions.thisEvent.toCopyItems(context, checked).sortedBy { it.uiCondition.name })
                    }
                    if (conditions.thisScenario.isNotEmpty()) {
                        add(ConditionCopyItem.HeaderItem(R.string.list_header_copy_conditions_this_scenario))
                        addAll(conditions.thisScenario.toCopyItems(context, checked).sortedBy { it.uiCondition.name })
                    }
                    if (conditions.otherScenario.isNotEmpty()) {
                        add(ConditionCopyItem.HeaderItem(R.string.list_header_copy_conditions_all))
                        addAll(conditions.otherScenario.toCopyItems(context, checked).sortedBy { it.uiCondition.name })
                    }
                },
                thisEventSize = if (conditions.thisEvent.isNotEmpty()) conditions.thisEvent.size + 1 else 0,
                thisScenarioSize = if (conditions.thisScenario.isNotEmpty()) conditions.thisScenario.size + 1 else 0,
                otherScenarioSize = if (conditions.otherScenario.isNotEmpty()) conditions.otherScenario.size + 1 else 0,
            )
        }

    val uiState: StateFlow<ConditionCopyUiState?> = allCopyItems
        .combine(searchQuery) { state, query ->
            if (query == null) state
            else if (query.isBlank()) state.copy(items = emptyList(), searchQuery = query)
            else state.copy(
                searchQuery = query,
                items = state.items
                    .filterIsInstance<ConditionCopyItem.ConditionItem>()
                    .filter { item -> item.uiCondition.name.contains(query, true) }
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)


    fun setCopyListType(triggerConditions: Boolean, allConditions: Boolean = false) {
        requestTriggerConditions.update { if (allConditions) 2 else if (triggerConditions) 1 else 0 }
    }

    fun toggleCheckedForCopy(condition: Condition, index: Int) {
        checkedForCopy.update { old ->
            if (old.contains(condition.id)) old - condition.id
            else old + (condition.id to ConditionWithIndex(condition, index))
        }
    }

    fun updateSearchQuery(query: String?) {
        searchQuery.value = query?.trim()
    }

    fun getConditionBitmap(condition: ScreenCondition.Image, onBitmapLoaded: (Bitmap?) -> Unit): Job =
        getImageConditionBitmap(bitmapRepository, condition, onBitmapLoaded)

    fun getConditionsCopy(): List<Condition> =
        uiState.value?.items?.mapNotNull { item ->
            if (item !is ConditionCopyItem.ConditionItem || !item.isChecked) return@mapNotNull null
            item.uiCondition.condition.createCopy()
        } ?: emptyList()


    fun conditionCopyShouldWarnUser(copyConditions: List<Condition>): Boolean {
        copyConditions.forEach { condition ->
            if (isConditionRelatedToUnreachableItemUseCase(condition)) return true
        }

        return false
    }

    fun getFixEventDialogArgument(conditionsToCopy: List<Condition>): FixEventChildrenCopyDialog.Arguments? {
        val editedEvent = editionRepository.editionState.getEditedEvent() ?: return null

        val allEvents = editionRepository.editionState.getAllEditedEvents()
        val editedEventIndex = allEvents.indexOfFirst { event -> editedEvent.id == event.id }
        if (editedEventIndex !in allEvents.indices) return null

        val newEvent = editedEvent.copyBase(
            conditions = editedEvent.conditions + conditionsToCopy
        )
        val resultingEventList = allEvents.toMutableList().apply {
            set(editedEventIndex, newEvent)
        }

        return FixEventChildrenCopyDialog.Arguments(
            resultingEventList = resultingEventList,
            parent = newEvent,
            showHelpMessage = true,
        )
    }

    fun saveCopyConditions(conditionCopies: List<Condition>) {
        conditionCopies.forEach { condition ->
            editionRepository.startConditionEdition(condition)
            editionRepository.upsertEditedCondition()
        }
    }

    private fun Condition.createCopy(): Condition =
        when (this) {
            is ScreenCondition -> editionRepository.editedItemsBuilder.createNewScreenConditionFrom(this)
            is TriggerCondition -> editionRepository.editedItemsBuilder.createNewTriggerConditionFrom(this)
        }

    private fun List<Condition>.toCopyItems(context: Context, checked: Map<Identifier, ConditionWithIndex>) = map { condition ->
        when (condition) {
            is ScreenCondition -> ConditionCopyItem.ConditionItem.Screen(
                uiCondition = condition.toUiScreenCondition(context, shortThreshold = true, inError = !condition.isComplete()),
                isChecked = checked.contains(condition.id),
            )
            is TriggerCondition -> ConditionCopyItem.ConditionItem.Trigger(
                uiCondition = condition.toUiTriggerCondition(context, inError = !condition.isComplete()),
                isChecked = checked.contains(condition.id),
            )
        }
    }

    private data class ConditionWithIndex(
        val condition: Condition,
        val index: Int,
    )
}
