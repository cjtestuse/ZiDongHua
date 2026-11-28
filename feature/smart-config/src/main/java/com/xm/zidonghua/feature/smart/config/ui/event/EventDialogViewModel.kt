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
package com.xm.zidonghua.feature.smart.config.ui.event

import com.xm.zidonghua.feature.smart.config.ui.condition.toConfigurationItem
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.domain.model.ConditionOperator
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.formatDuration
import com.xm.zidonghua.core.ui.bindings.dropdown.parseDurationMs
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.toUiAction
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.*
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.feature.smart.config.utils.getImageConditionBitmap

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@OptIn(FlowPreview::class)
class EventDialogViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val bitmapRepository: BitmapRepository,
    private val editionRepository: EditionRepository,
) : ViewModel() {

    private val userEventCooldownTimeUnit: MutableStateFlow<TimeUnitDropDownItem?> =
        MutableStateFlow(editionRepository.editionState.getEditedEvent()?.getInitialCooldownTimeUnit())

    private val cooldownInput = MutableStateFlow<String?>(null)

    private var cachedCooldownMs: Long = (editionRepository.editionState.getEditedEvent())
        ?.cooldownMs?.takeIf { it > 0 }
        ?: 100L

    /** Tells if the user is currently editing an event. If that's not the case, dialog should be closed. */
    val isEditingEvent: Flow<Boolean> = editionRepository.isEditingEvent
        .distinctUntilChanged()
        .debounce(1000.milliseconds)

    val uiState: StateFlow<EventDialogUiState?> = combine(editionRepository.editionState.editedEventState,
        userEventCooldownTimeUnit, editionRepository.sceneNamesForDisplay) { eventsState, cooldownTimeUnit, sceneNames ->
            val event = eventsState.value ?: return@combine null
            event.toUiState(
                context = context,
                hasUnsavedModifications = eventsState.hasChanged,
                canBeSaved = eventsState.canBeSaved,
                cooldownTimeUnit = cooldownTimeUnit,
                sceneNames = sceneNames,
            )
        }.combine(editionRepository.editionState.editedRulesState) { state, rules ->
            if (state is EventDialogUiState.RuleEvent) {
                val current = editionRepository.editionState.getEditedEvent()
                state.copy(hasScreenChecks = current?.conditions.orEmpty().any { it is ScreenCondition } ||
                    rules.value.orEmpty().any { rule -> rule.id != current?.id && rule.conditions.any { it is ScreenCondition } })
            } else state
        }.combine(editionRepository.editionState.scenarioState) { state, scenario ->
            if (state is EventDialogUiState.RuleEvent) state.copy(sceneRandomize = scenario.value?.randomize == true)
            else state
        }.combine(cooldownInput) { state, input ->
            if (state is EventDialogUiState.RuleEvent && input != null) state.copy(cooldownValue = input)
            else state
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)



    internal fun getEditedRule(): RuleEvent? = editionRepository.editionState.getEditedEvent()
    internal fun setRandomization(enabled: Boolean?) {
        getEditedRule()?.takeIf { it.randomize != enabled }?.let {
            editionRepository.updateEditedEvent(it.copy(randomize = enabled))
        }
    }
    internal fun setActionGroupRepetition(repetition: com.xm.zidonghua.core.domain.model.event.ActionGroupRepetition) {
        getEditedRule()?.let { editionRepository.updateEditedEvent(it.copy(actionGroupRepetition = repetition)) }
    }

    fun getDebugRule(): RuleEvent? = editionRepository.editionState.getEditedEvent()?.takeIf { it.isComplete() }

    fun hasUnsavedModifications(): Boolean = uiState.value?.hasUnsavedModifications == true

    fun isEventHaveRelatedActions(): Boolean = editionRepository.editionState.isEditedEventReferencedByAction()

    fun getConditionBitmap(condition: ScreenCondition.Image, onBitmapLoaded: (Bitmap?) -> Unit): Job =
        getImageConditionBitmap(bitmapRepository, condition, onBitmapLoaded)

    fun setEventName(newName: String) {
        updateEditedEvent { oldValue -> oldValue.copy(name = newName) }
    }

    fun setConditionOperator(@ConditionOperator operator: Int) {
        updateEditedEvent { oldValue ->
            oldValue.copyBase(conditionOperator = operator)
        }
    }

    fun setRepeatCount(count: Int) = updateEditedEvent { it.copy(repeatCount = count) }

    fun toggleInfiniteRepeat() = updateEditedEvent { it.copy(isRepeatInfinite = !it.isRepeatInfinite) }

    fun toggleEventState() {
        updateEditedEvent { oldValue ->
            oldValue.copyBase(enabledOnStart = !oldValue.enabledOnStart)
        }
    }

    fun toggleKeepDetectingState() {
        updateEditedEvent { oldValue ->
            oldValue.copy(keepDetecting = !oldValue.keepDetecting)
        }
    }

    fun toggleCooldownState() {
        cooldownInput.value = null
        updateEditedEvent { oldValue ->
            if (oldValue.cooldownMs == 0L) {
                val unit = userEventCooldownTimeUnit.value ?: TimeUnitDropDownItem.Milliseconds
                userEventCooldownTimeUnit.update { unit }
                oldValue.copy(cooldownMs = cachedCooldownMs)
            } else {
                oldValue.copy(cooldownMs = 0L)
            }
        }
    }

    fun setCooldownTimeUnit(timeUnit: TimeUnitDropDownItem) {
        if (userEventCooldownTimeUnit.value == timeUnit) return
        val event = editionRepository.editionState.getEditedEvent() ?: return
        val oldUnit = userEventCooldownTimeUnit.value ?: TimeUnitDropDownItem.Milliseconds
        val input = cooldownInput.value ?: oldUnit.formatDuration(event.cooldownMs)
        userEventCooldownTimeUnit.value = timeUnit
        if (event.cooldownMs != 0L) setCooldownInput(input)
    }



    fun setCooldownInput(value: String) {
        cooldownInput.value = value
        val timeUnit = userEventCooldownTimeUnit.value ?: TimeUnitDropDownItem.Milliseconds
        val duration = value.parseDurationMs(timeUnit).takeIf { it > 0L } ?: -1L
        if (duration > 0) cachedCooldownMs = duration
        updateEditedEvent { it.copy(cooldownMs = duration) }
    }

    private fun updateEditedEvent(closure: (oldValue: RuleEvent) -> RuleEvent?) {
        editionRepository.editionState.getEditedEvent()?.let { oldValue ->
            viewModelScope.launch {
                closure(oldValue)?.let { newValue ->
                    editionRepository.updateEditedEvent(newValue)
                }
            }
        }
    }

    private fun RuleEvent.toUiState(
        context: Context,
        hasUnsavedModifications: Boolean,
        canBeSaved: Boolean,
        cooldownTimeUnit: TimeUnitDropDownItem?,
        sceneNames: Map<com.xm.zidonghua.core.base.identifier.Identifier, String>,
    ): EventDialogUiState =
        toScreenEventUiState(context, hasUnsavedModifications, canBeSaved, cooldownTimeUnit ?: TimeUnitDropDownItem.Seconds, sceneNames)

    private fun RuleEvent.toScreenEventUiState(
        context: Context,
        hasUnsavedModifications: Boolean,
        canBeSaved: Boolean,
        cooldownTimeUnit: TimeUnitDropDownItem,
        sceneNames: Map<com.xm.zidonghua.core.base.identifier.Identifier, String>,
    ) = EventDialogUiState.RuleEvent(
        canBeSaved = canBeSaved,
        hasUnsavedModifications = hasUnsavedModifications,
        name = name,
        nameError = name.isBlank(),
        enabledOnStart = enabledOnStart,
        conditionOperator = conditionOperator,
        actionGroupRepetition = actionGroupRepetition,
        randomize = randomize,
        repeatCount = repeatCount,
        isRepeatInfinite = isRepeatInfinite,
        keepDetecting = keepDetecting,
        cooldownEnabled = cooldownMs != 0L,
        cooldownError = cooldownMs < 0L,
        cooldownUnit = cooldownTimeUnit,
        cooldownValue = cooldownTimeUnit.formatDuration(cooldownMs),
        actionsItems = actions.map { action -> action.toChildItem(context, this, !isActionCompatible(action), sceneNames) },
        imageConditionsItems = conditions.map { condition ->
            condition.toConfigurationItem(context)
        },
    )

    private fun Action.toChildItem(context: Context, event: RuleEvent, error: Boolean,
        sceneNames: Map<com.xm.zidonghua.core.base.identifier.Identifier, String>): EventChildrenItem {
        val ui = toUiAction(context, event, inError = error, sceneNames = sceneNames)
        return EventChildrenItem(ui.icon, error, ui.name, ui.description, id)
    }

    fun getAction(index: Int): Action? = editionRepository.editionState.getEditedEventActions<Action>()?.getOrNull(index)
    fun getCondition(index: Int): Condition? = editionRepository.editionState.getEditedEventConditions<Condition>()?.getOrNull(index)

    private fun RuleEvent.getInitialCooldownTimeUnit(): TimeUnitDropDownItem? =
        when {
                cooldownMs >= 60000 && cooldownMs % 60000 == 0L -> TimeUnitDropDownItem.Minutes
                cooldownMs >= 1000 && cooldownMs % 1000 == 0L -> TimeUnitDropDownItem.Seconds
                else -> TimeUnitDropDownItem.Milliseconds
        }

}
