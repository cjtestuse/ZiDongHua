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

import com.xm.zidonghua.core.ui.validation.validationError

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import android.text.InputFilter
import android.widget.NumberPicker
import android.widget.TimePicker
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.describeTimerSchedule
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.timerScheduleError
import com.google.android.material.color.MaterialColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.bindings.dropdown.setSelectedItem
import com.xm.zidonghua.core.ui.bindings.dropdown.timeUnitDropdownItems
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.ui.bindings.fields.setChecked
import com.xm.zidonghua.core.ui.bindings.fields.setDescription
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.core.ui.bindings.fields.setupDescriptions
import com.xm.zidonghua.core.ui.utils.NumberInputFilter
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigConditionTimerBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.OnConditionConfigCompleteListener

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch

class TimerReachedConditionDialog(
    private val listener: OnConditionConfigCompleteListener,
    private val purpose: com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose = com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose.START,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** The view model for this dialog. */
    private val viewModel: TimerReachedConditionViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { timerReachedConditionViewModel() },
    )
    /** ViewBinding containing the views for this dialog. */
    private lateinit var viewBinding: DialogConfigConditionTimerBinding

    private val modeItems = TimerScheduleMode.entries.map(::TimerScheduleModeItem)
    private var renderingCalendar = false
    private var calendarState: TimerCalendarConfiguration? = null
    private val weekdayChips = mutableMapOf<Int, Chip>()

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogConfigConditionTimerBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.apply {
                dialogTitle.text = purpose.editorTitle(context, R.string.dialog_title_timer_reached)

                buttonDismiss.setDebouncedOnClickListener { back() }
                buttonSave.apply {
                    visibility = View.VISIBLE
                    setDebouncedOnClickListener {
                        viewModel.normalizeSchedule()
                        listener.onConfirmClicked()
                        super.back()
                    }
                }
                buttonDelete.apply {
                    visibility = View.VISIBLE
                    setDebouncedOnClickListener {
                        context.showDeleteConfirmationDialog {
                            listener.onDeleteClicked()
                            super.back()
                        }
                    }
                }
            }

            fieldName.apply {
                setLabel(R.string.generic_name)
                setOnTextChangedListener { viewModel.setName(it.toString()) }
                textField.filters = arrayOf<InputFilter>(
                    InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length))
                )
            }
            hideSoftInputOnFocusLoss(fieldName.textField)

            timerModeField.setItems(
                label = context.getString(R.string.timer_schedule_mode_label), items = modeItems,
                onItemSelected = { viewModel.setScheduleMode(it.mode) },
            )
            val weekdayLabels = context.resources.getStringArray(R.array.timer_schedule_weekday_chips)
            (1..7).forEach { day ->
                val value = day % 7
                val chip = (LayoutInflater.from(context).inflate(R.layout.item_timer_weekday, scheduleWeekdays, false) as Chip).apply {
                    id = View.generateViewId(); text = weekdayLabels[day - 1]; isCheckable = true
                    setEnsureMinTouchTargetSize(true)
                    setOnCheckedChangeListener { _, checked -> if (!renderingCalendar) viewModel.setScheduleWeekday(value, checked) }
                }
                weekdayChips[value] = chip; scheduleWeekdays.addView(chip)
            }
            buttonScheduleTime.setDebouncedOnClickListener { showTimePicker() }
            buttonScheduleDay.setDebouncedOnClickListener { showMonthDayPicker() }
            cronField.apply {
                setLabel(R.string.timer_schedule_cron_label)
                textLayout.helperText = context.getString(R.string.timer_schedule_cron_hint)
                textField.filters = arrayOf(InputFilter.LengthFilter(256))
                textField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setOnTextChangedListener { viewModel.setCronExpression(it.toString()) }
            }
            hideSoftInputOnFocusLoss(cronField.textField)

            editDurationLayout.apply {
                textField.filters = arrayOf(NumberInputFilter(Double::class))
                setLabel(R.string.input_field_label_timer_duration_no_unit)
                setOnTextChangedListener {
                    viewModel.setDurationInput(it.toString())
                }
            }
            hideSoftInputOnFocusLoss(editDurationLayout.textField)

            timeUnitField.setItems(
                label = context.getString(R.string.dropdown_label_time_unit),
                items = timeUnitDropdownItems,
                onItemSelected = { editDurationLayout.textField.clearFocus(); viewModel.setTimeUnit(it) },
            )

            fieldIsReset.apply {
                setTitle(context.getString(R.string.field_timer_restart_title))
                setupDescriptions(
                    listOf(
                        context.getString(R.string.field_timer_restart_desc_off),
                        context.getString(R.string.field_timer_restart_desc_on),
                    )
                )
                setOnClickListener(viewModel::toggleRestartWhenReached)
            }
        }

        return viewBinding.root
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.layoutTopBar.setDraftCompletion()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch { viewModel.isEditingCondition.collect(::onConditionEditingStateChanged) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.name.collect(viewBinding.fieldName::setText) }
                launch { viewModel.nameError.collect(viewBinding.fieldName::setError)}
                launch { viewModel.duration.collect(::updateDuration) }
                launch { viewModel.durationError.collect { viewBinding.editDurationLayout.setError(R.string.config_duration_error, it) }}
                launch { viewModel.selectedUnitItem.collect(viewBinding.timeUnitField::setSelectedItem) }
                launch { viewModel.restartWhenReached.collect(::updateIsResetField) }
                launch { viewModel.calendarConfiguration.collect(::renderCalendarConfiguration) }
                launch { viewModel.calendarPreview.collect(::renderCalendarPreview) }
                launch { viewModel.conditionCanBeSaved.collect(::updateSaveButton) }
            }
        }
    }

    private fun renderCalendarConfiguration(state: TimerCalendarConfiguration) {
        calendarState = state
        renderingCalendar = true
        viewBinding.apply {
            timerModeField.setSelectedItem(modeItems.first { it.mode == state.mode })
            delayFields.isVisible = state.mode == TimerScheduleMode.DELAY
            calendarFields.isVisible = state.mode != TimerScheduleMode.DELAY
            buttonScheduleTime.isVisible = state.mode != TimerScheduleMode.CRON
            buttonScheduleTime.text = context.getString(R.string.timer_schedule_time, String.format(Locale.ROOT, "%02d:%02d", state.hour, state.minute))
            weekFields.isVisible = state.mode == TimerScheduleMode.WEEKLY
            weekdayChips.forEach { (day, chip) -> chip.isChecked = day in state.weekdays }
            monthFields.isVisible = state.mode == TimerScheduleMode.MONTHLY
            buttonScheduleDay.text = context.getString(R.string.timer_schedule_month_date, state.monthDay)
            cronField.root.isVisible = state.mode == TimerScheduleMode.CRON
            cronExamples.isVisible = state.mode == TimerScheduleMode.CRON
            scheduleAdvancedNote.isVisible = state.mode == TimerScheduleMode.CRON
            if (!cronField.textField.hasFocus() && cronField.textField.text.toString() != state.expression)
                cronField.textField.setText(state.expression)
            scheduleLimit.text = state.finiteRuleLimit?.let { context.getString(R.string.timer_schedule_limit_finite, it) }
                ?: context.getString(R.string.timer_schedule_limit)
        }
        renderingCalendar = false
    }
    private fun renderCalendarPreview(preview: TimerCalendarPreview) {
        val error = context.timerScheduleError(preview)
        viewBinding.apply {
            cronField.textLayout.validationError = error.takeIf { calendarState?.mode == TimerScheduleMode.CRON }
            scheduleSummary.text = error ?: preview.plan?.let { context.describeTimerSchedule(it) }.orEmpty()
            scheduleSummary.setTextColor(MaterialColors.getColor(scheduleSummary,
                if (error != null) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurface))
            val locale = context.resources.configuration.locales[0]
            val formatter = SimpleDateFormat("yyyy-MM-dd EEE HH:mm", locale).apply { timeZone = java.util.TimeZone.getTimeZone(preview.zoneId) }
            scheduleNextTimes.text = preview.nextTimes.joinToString("\n") { formatter.format(Date(it)) }
            scheduleZone.text = context.getString(R.string.timer_schedule_zone, preview.zoneId)
        }
    }
    private fun showTimePicker() {
        val state = calendarState ?: return
        val picker = (LayoutInflater.from(context).inflate(R.layout.dialog_timer_time_picker, null) as TimePicker)
            .apply { setIs24HourView(true); hour = state.hour; minute = state.minute }
        MaterialAlertDialogBuilder(context).setTitle(R.string.timer_schedule_time_title).setView(picker)
            .setPositiveButton(android.R.string.ok) { _, _ -> picker.clearFocus(); viewModel.setScheduleTime(picker.hour, picker.minute) }
            .setNegativeButton(android.R.string.cancel, null).create().showAsOverlay()
    }
    private fun showMonthDayPicker() {
        val state = calendarState ?: return
        val content = LayoutInflater.from(context).inflate(R.layout.dialog_timer_day_picker, null)
        val picker = content.findViewById<NumberPicker>(R.id.timer_day_picker).apply {
            minValue = 1; maxValue = 31; value = state.monthDay
            displayedValues = (1..31).map { context.getString(R.string.timer_schedule_day_item, it) }.toTypedArray()
        }
        MaterialAlertDialogBuilder(context).setTitle(R.string.timer_schedule_month_day).setView(content)
            .setPositiveButton(android.R.string.ok) { _, _ -> picker.clearFocus(); viewModel.setScheduleMonthDay(picker.value) }
            .setNegativeButton(android.R.string.cancel, null).create().showAsOverlay()
    }

    override fun back() {
        if (viewModel.hasUnsavedModifications()) {
            context.showCloseWithoutSavingDialog {
                listener.onDismissClicked()
                super.back()
            }
            return
        }

        listener.onDismissClicked()
        super.back()
    }

    private fun updateDuration(newDuration: String?) {
        viewBinding.editDurationLayout.setText(newDuration, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
    }

    private fun updateSaveButton(canBeSaved: Boolean) {
        viewBinding.layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, canBeSaved)
    }

    private fun updateIsResetField(resetWhenReached: Boolean) {
        viewBinding.fieldIsReset.apply {
            setChecked(resetWhenReached)
            setDescription(if (resetWhenReached) 1 else 0)
        }
    }

    private fun onConditionEditingStateChanged(isEditing: Boolean) {
        if (!isEditing) finish()
    }
}
