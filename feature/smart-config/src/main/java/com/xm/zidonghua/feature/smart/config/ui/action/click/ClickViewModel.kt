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
package com.xm.zidonghua.feature.smart.config.ui.action.click

import android.content.Context
import com.xm.zidonghua.core.common.actions.GESTURE_DURATION_MAX_VALUE
import com.xm.zidonghua.core.ui.model.ClickMode
import com.xm.zidonghua.core.ui.model.ClickModeValues
import com.xm.zidonghua.core.ui.model.resolveName
import android.graphics.Point
import androidx.core.content.ContextCompat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.domain.ext.getConditionBitmap
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.ui.utils.createColorIndicatorDrawable
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.UiScreenCondition
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.toUiScreenCondition

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@OptIn(FlowPreview::class)
class ClickViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bitmapRepository: BitmapRepository,
    private val editionRepository: EditionRepository,
) : ViewModel() {

    /** RuleEvent configuration shared preferences. */

    /** The action being configured by the user. */
    private val configuredClick = editionRepository.editionState.editedActionState
        .mapNotNull { action -> action.value }
        .filterIsInstance<Click>()

    private val editedActionHasChanged: StateFlow<Boolean> =
        editionRepository.editionState.editedActionState
            .map { it.hasChanged }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Tells if the user is currently editing an action. If that's not the case, dialog should be closed. */
    val isEditingAction: Flow<Boolean> = editionRepository.isEditingAction
        .distinctUntilChanged()
        .debounce(1000.milliseconds)

    val uiState: StateFlow<ClickUiState?> = combine(
        configuredClick,
        editionRepository.editionState.editedEventState,
        editionRepository.editionState.editedActionState,
        editionRepository.editionState.editedEventScreenConditionsState,
    ) { click, event, actionState, conditionsState ->

        val evt = event.value ?: return@combine null
        click.toDialogUiState(
            context = context,
            event = evt,
            hasUnsavedModifications = actionState.hasChanged,
            canBeSaved = actionState.canBeSaved,
            availableConditions = conditionsState.value
                ?.filter { it.shouldBeDetected }
                ?.map { it.toUiScreenCondition(context = context, shortThreshold = true, inError = !it.isComplete()) }
                ?: emptyList()
            )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun getEditedClick(): Click? =
        editionRepository.editionState.getEditedAction<Click>()

    fun hasUnsavedModifications(): Boolean = editedActionHasChanged.value

    private fun Click.modeValues() = ClickModeValues(pressDuration ?: 0, repeatCount, isRepeatInfinite, repeatDelayMs)

    internal fun selectClickMode(mode: ClickMode) {
        val click = getEditedClick() ?: return
        val values = mode.applyTo(click.modeValues())
        updateClick(click.copy(pressDuration = values.pressDurationMs, repeatCount = values.count,
            isRepeatInfinite = values.infinite, repeatDelayMs = values.delayMs,
            name = mode.resolveName(context, click.name, context.getString(R.string.default_click_name))))
    }

    private fun updateClick(click: Click) {
        val mode = ClickMode.infer(click.modeValues())
        editionRepository.updateEditedAction(click.copy(name = if (click.name.isNullOrBlank()) click.name
            else mode.resolveName(context, click.name, context.getString(R.string.default_click_name))))
    }

    /**
     * Set the name of the click.
     * @param name the new name.
     */
    fun setRepeatCount(count: Int) {
        getEditedClick()?.let { updateClick(it.copy(repeatCount = count)) }
    }

    fun toggleInfiniteRepeat() {
        getEditedClick()?.let { updateClick(it.copy(isRepeatInfinite = !it.isRepeatInfinite)) }
    }

    fun setRepeatDelay(delay: Long) {
        getEditedClick()?.let { updateClick(it.copy(repeatDelayMs = delay)) }
    }

    fun setName(name: String) {
        editionRepository.editionState.getEditedAction<Click>()?.let { click ->
            editionRepository.updateEditedAction(click.copy(name = "" + name))
        }
    }

    /** Set if this click should be made on the detected condition. */
    fun setClickOnCondition(newType: Click.PositionType) {
        editionRepository.editionState.getEditedAction<Click>()?.let { click ->
            editionRepository.updateEditedAction(click.copy(positionType = newType, clickOnConditionId = if (newType == Click.PositionType.USER_SELECTED) null else click.clickOnConditionId))
        }
    }

    /**
     * Set the position of the click.
     * @param position the new position.
     */
    fun setPosition(position: Point) {
        editionRepository.editionState.getEditedAction<Click>()?.let { click ->
            editionRepository.updateEditedAction(click.copy(position = position, positionType = Click.PositionType.USER_SELECTED, clickOnConditionId = null))
        }
    }

    /**
     * Set the press duration of the click.
     * @param durationMs the new duration in milliseconds.
     */
    fun setPressDuration(durationMs: Long?) {
        editionRepository.editionState.getEditedAction<Click>()?.let { click ->
            updateClick(click.copy(pressDuration = durationMs))
        }
    }

    /** Set the condition to click on when the events conditions are fulfilled. */
    fun setConditionToBeClicked(condition: ScreenCondition) {
        editionRepository.editionState.getEditedAction<Click>()?.let { click ->
            editionRepository.updateEditedAction(click.copy(clickOnConditionId = condition.id))
        }
    }

    private suspend fun Click.toDialogUiState(
        context: Context,
        event: RuleEvent,
        availableConditions: List<UiScreenCondition>,
        hasUnsavedModifications: Boolean,
        canBeSaved: Boolean,
    ) : ClickUiState {
        val positionState = when {
            !event.supportsDetectedPosition() ->
                context.getUserSelectedClickPositionState(this, forced = true).let { state ->
                    if (positionType == Click.PositionType.ON_DETECTED_CONDITION) state.copy(
                        isSelectorInError = true, selectorDescription = context.getString(R.string.rule_fixed_position_required))
                    else state
                }

            this.positionType == Click.PositionType.USER_SELECTED ->
                context.getUserSelectedClickPositionState(this, forced = false)

            this.positionType == Click.PositionType.ON_DETECTED_CONDITION && event.conditionOperator == OR ->
                context.getOnConditionWithOrPositionState(this)

            this.positionType == Click.PositionType.ON_DETECTED_CONDITION && event.conditionOperator == AND ->
                context.getOnConditionWithAndPositionState(event, this, availableConditions)

            else -> null
        }

        return ClickUiState(
            repeatCount = repeatCount,
            isRepeatInfinite = isRepeatInfinite,
            repeatDelayMs = repeatDelayMs,
            canBeSaved = canBeSaved && event.isActionCompatible(this),
            hasUnsavedModifications = hasUnsavedModifications,
            name = name,
            nameError = name?.isBlank() ?: true,
            pressDuration = pressDuration?.toString().orEmpty(),
            pressDurationError = (pressDuration ?: -1) !in 1L..GESTURE_DURATION_MAX_VALUE,
            positionState = positionState,
            availableConditions = availableConditions,
            clickModeSummary = ClickMode.infer(modeValues()).name(context),
        )
    }

    private fun Context.getUserSelectedClickPositionState(click: Click, forced: Boolean): ClickPositionUiState =
        ClickPositionUiState(
            positionType = Click.PositionType.USER_SELECTED,
            isTypeFieldVisible = !forced,
            isSelectorEnabled = true,
            selectorTitle = getString(R.string.field_click_position_title),
            selectorDescription =
                if (click.position == null) getString(R.string.generic_select_the_position)
                else getString(R.string.field_click_position_desc, click.position?.x ?: 0, click.position?.y ?: 0),
            isSelectorInError = click.position == null,
            isClickOffsetEnabled = false,
            isClickOffsetVisible = !forced,
            clickOffsetDescription = getClickOffsetString(click),
        )

    private fun Context.getOnConditionWithOrPositionState(click: Click): ClickPositionUiState =
        ClickPositionUiState(
            positionType = Click.PositionType.ON_DETECTED_CONDITION,
            isTypeFieldVisible = true,
            isSelectorEnabled = false,
            selectorTitle = getString(R.string.field_condition_selection_title_or_operator),
            selectorDescription = getString(R.string.field_condition_selection_desc_or_operator),
            isSelectorInError = false,
            isClickOffsetVisible = true,
            isClickOffsetEnabled = true,
            clickOffsetDescription = getClickOffsetString(click),
        )

    private suspend fun Context.getOnConditionWithAndPositionState(
        event: RuleEvent,
        click: Click,
        availableConditions: List<UiScreenCondition>,
    ): ClickPositionUiState {
        val conditionToClick = event.conditions.find { condition -> click.clickOnConditionId == condition.id }

        val conditionVisualization = when (conditionToClick) {
            is ScreenCondition.Color -> createColorIndicatorDrawable(conditionToClick.color)
            is ScreenCondition.Image -> bitmapRepository.getConditionBitmap(conditionToClick)
            is ScreenCondition.Number -> ContextCompat.getDrawable(this, R.drawable.ic_number_condition)
            is ScreenCondition.Text -> ContextCompat.getDrawable(this, R.drawable.ic_text_condition)
            else -> null
        }

        return ClickPositionUiState(
            positionType = Click.PositionType.ON_DETECTED_CONDITION,
            isTypeFieldVisible = true,
            isSelectorEnabled = availableConditions.isNotEmpty(),
            selectorTitle = getString(R.string.field_condition_selection_title_and_operator),
            selectorDescription =
                if (conditionToClick == null || conditionVisualization == null) getString(R.string.field_condition_selection_desc_and_operator_not_found)
                else getString(R.string.field_condition_selection_desc_and_operator, conditionToClick.name),
            selectorVisualization = conditionVisualization,
            isSelectorInError = availableConditions.isNotEmpty() && (conditionToClick == null || conditionVisualization == null),
            isClickOffsetVisible = true,
            isClickOffsetEnabled = true,
            clickOffsetDescription = getClickOffsetString(click),
        )
    }

    private fun Context.getClickOffsetString(click: Click): String {
        val offset =
            if (click.positionType == Click.PositionType.ON_DETECTED_CONDITION) click.clickOffset
            else null

        return offset?.let { getString(R.string.field_click_offset_desc, it.x, it.y) }
            ?: getString(R.string.field_click_offset_desc_none)
    }
}
