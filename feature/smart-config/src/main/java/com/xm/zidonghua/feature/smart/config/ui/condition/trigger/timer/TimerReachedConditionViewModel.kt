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
package com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer

import com.xm.zidonghua.core.domain.model.schedule.CronSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import java.util.TimeZone
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.findAppropriateTimeUnit
import com.xm.zidonghua.core.ui.bindings.dropdown.formatDuration
import com.xm.zidonghua.core.ui.bindings.dropdown.parseDurationMs
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.take
import javax.inject.Inject

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class TimerReachedConditionViewModel@Inject constructor(
    private val editionRepository: EditionRepository,
): ViewModel() {

    private val initialTimer = editionRepository.editionState.getEditedCondition<TriggerCondition.OnTimerReached>()
    private val initialPlan = initialTimer?.cronExpression?.let(CronSchedule::parseOrNull)
    private val selectedMode = MutableStateFlow(initialPlan?.initialEditorMode()
        ?: if (initialTimer?.isScheduled == true) TimerScheduleMode.CRON else TimerScheduleMode.DELAY)
    private var chosenHour = initialPlan?.hours?.singleOrNull() ?: 8
    private var chosenMinute = initialPlan?.minutes?.singleOrNull() ?: 0
    private var chosenDays = initialPlan?.takeIf { it.fields[4] != "*" }?.weekdays ?: setOf(1)
    private var chosenMonthDay = initialPlan?.days?.singleOrNull() ?: 1

    /** The condition being configured by the user. */
    private val configuredCondition: Flow<TriggerCondition.OnTimerReached> =
        editionRepository.editionState.editedTriggerConditionState
            .mapNotNull { it.value }
            .filterIsInstance<TriggerCondition.OnTimerReached>()

    private val editedConditionHasChanged: StateFlow<Boolean> =
        editionRepository.editionState.editedTriggerConditionState
            .map { it.hasChanged }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Tells if the user is currently editing a condition. If that's not the case, dialog should be closed. */
    val isEditingCondition: Flow<Boolean> = editionRepository.isEditingCondition
        .distinctUntilChanged()
        .debounce(1000)

    /** The type of detection currently selected by the user. */
    val name: Flow<String?> = configuredCondition.map { it.name }.take(1)
    /** Tells if the condition name is valid or not. */
    val nameError: Flow<Boolean> = configuredCondition.map { it.name.isBlank() }

    private val _selectedUnitItem: MutableStateFlow<TimeUnitDropDownItem> = MutableStateFlow(
        editionRepository.editionState.getEditedCondition<TriggerCondition.OnTimerReached>()?.let { condition ->
            condition.durationMs.findAppropriateTimeUnit()
        } ?: TimeUnitDropDownItem.Milliseconds
    )
    val selectedUnitItem: Flow<TimeUnitDropDownItem> = _selectedUnitItem

    // Keep the user's numeric text independent of the selected unit.
    private val durationInput = MutableStateFlow(
        _selectedUnitItem.value.formatDuration(initialTimer?.durationMs ?: 0L)
    )
    val duration: Flow<String> = durationInput

    /** Tells if the pause duration value is valid or not. */
    val durationError: Flow<Boolean> = configuredCondition.map { it.durationMs <= 0 }

    val restartWhenReached: Flow<Boolean> = configuredCondition.map { it.restartWhenReached }

    /** Tells if the configured condition is valid and can be saved. */
    val conditionCanBeSaved: Flow<Boolean> = editionRepository.editionState.editedTriggerConditionState.map { condition ->
        condition.canBeSaved
    }

    internal val calendarConfiguration: Flow<TimerCalendarConfiguration> = combine(configuredCondition, selectedMode) { condition, mode ->
        val rule = editionRepository.editionState.getEditedEvent()
        TimerCalendarConfiguration(mode, chosenHour, chosenMinute, chosenDays, chosenMonthDay,
            condition.cronExpression.orEmpty(), rule?.takeUnless { it.isRepeatInfinite }?.repeatCount)
    }
    private val minuteTicks: Flow<Long> = flow {
        while (currentCoroutineContext().isActive) {
            val now = System.currentTimeMillis()
            emit(now)
            delay(60_000 - Math.floorMod(now, 60_000L))
        }
    }
    internal val calendarPreview: Flow<TimerCalendarPreview> = selectedMode.flatMapLatest { mode ->
        if (mode == TimerScheduleMode.DELAY) flowOf(TimerCalendarPreview())
        else combine(calendarConfiguration, minuteTicks) { configuration, now -> configuration to now }
            .mapLatest { (configuration, now) -> withContext(Dispatchers.Default) {
                calendarPreview(configuration, now, TimeZone.getDefault())
            } }
    }

    fun setScheduleMode(mode: TimerScheduleMode) {
        if (mode == selectedMode.value) return
        val current = editionRepository.editionState.getEditedCondition<TriggerCondition.OnTimerReached>()
        if (selectedMode.value == TimerScheduleMode.CRON) current?.cronExpression?.let(CronSchedule::parseOrNull)?.let { plan ->
            plan.hours.singleOrNull()?.let { chosenHour = it }; plan.minutes.singleOrNull()?.let { chosenMinute = it }
            if (plan.fields[4] != "*") chosenDays = plan.weekdays
            plan.days.singleOrNull()?.let { chosenMonthDay = it }
        }
        selectedMode.value = mode
        updateEditedCondition { it.copy(cronExpression = when (mode) {
            TimerScheduleMode.DELAY -> null
            TimerScheduleMode.CRON -> current?.cronExpression ?: presetExpression(TimerScheduleMode.DAILY)
            else -> presetExpression(mode)
        }) }
    }
    fun setScheduleTime(hour: Int, minute: Int) {
        if (hour !in 0..23 || minute !in 0..59) return
        chosenHour = hour; chosenMinute = minute; updatePreset()
    }
    fun setScheduleWeekday(day: Int, checked: Boolean) {
        if (day !in 0..6) return
        chosenDays = if (checked) chosenDays + day else chosenDays - day
        updatePreset()
    }
    fun setScheduleMonthDay(day: Int) {
        if (day !in 1..31) return
        chosenMonthDay = day; updatePreset()
    }
    fun setCronExpression(expression: String) {
        if (selectedMode.value == TimerScheduleMode.CRON) updateEditedCondition { it.copy(cronExpression = expression) }
    }
    fun normalizeSchedule() {
        updateEditedCondition { condition -> condition.cronExpression?.let(CronSchedule::parseOrNull)
            ?.let { condition.copy(cronExpression = it.expression) } }
    }
    private fun updatePreset() {
        if (selectedMode.value != TimerScheduleMode.DELAY && selectedMode.value != TimerScheduleMode.CRON)
            updateEditedCondition { it.copy(cronExpression = presetExpression(selectedMode.value)) }
    }
    private fun presetExpression(mode: TimerScheduleMode): String = when (mode) {
        TimerScheduleMode.WEEKLY -> "$chosenMinute $chosenHour * * ${chosenDays.sorted().joinToString(",").ifEmpty { "-" }}"
        TimerScheduleMode.MONTHLY -> "$chosenMinute $chosenHour $chosenMonthDay * *"
        else -> "$chosenMinute $chosenHour * * *"
    }

    fun hasUnsavedModifications(): Boolean =
        editedConditionHasChanged.value

    /**
     * Set the configured condition name.
     * @param name the new condition name.
     */
    fun setName(name: String) {
        updateEditedCondition { it.copy(name = name) }
    }

    /**
     * Set the duration of the pause.
     * @param duration the new duration in milliseconds.
     */
    fun setDuration(duration: Long?) {
        setDurationInput(duration?.toString().orEmpty())
    }

    fun setDurationInput(value: String) {
        durationInput.value = value
        updateEditedCondition { it.copy(durationMs = value.parseDurationMs(_selectedUnitItem.value)) }
    }

    fun setTimeUnit(unit: TimeUnitDropDownItem) {
        if (_selectedUnitItem.value == unit) return
        _selectedUnitItem.value = unit
        setDurationInput(durationInput.value)
    }

    fun toggleRestartWhenReached() {
        updateEditedCondition { oldValue ->
            oldValue.copy(restartWhenReached = !oldValue.restartWhenReached)
        }
    }

    private fun updateEditedCondition(
        closure: (oldValue: TriggerCondition.OnTimerReached) -> TriggerCondition.OnTimerReached?,
    ) {
        editionRepository.editionState.getEditedCondition<TriggerCondition.OnTimerReached>()?.let { condition ->
            closure(condition)?.let { newValue ->
                editionRepository.updateEditedCondition(newValue)
            }
        }
    }
}
