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

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.core.ui.bindings.fields.setupExecutionCount
import com.xm.zidonghua.core.ui.bindings.fields.updateExecutionCount
import androidx.appcompat.widget.TooltipCompat
import com.xm.zidonghua.feature.smart.config.ui.common.starters.withScreenCapture
import com.xm.zidonghua.feature.smart.config.ui.debug.RuleDebugOverlayMenu
import com.xm.zidonghua.feature.smart.config.ui.recording.openInsertion
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import com.xm.zidonghua.core.ui.bindings.dialogs.setActionLabel
import com.xm.zidonghua.core.ui.validation.setRequirementLabel
import android.text.InputFilter
import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonVisibility
import com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.bindings.dropdown.setSelectedItem
import com.xm.zidonghua.core.ui.bindings.fields.setChecked
import com.xm.zidonghua.core.ui.bindings.fields.setDescription
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setLabel
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setOnTextChangedListener
import com.xm.zidonghua.core.ui.bindings.fields.setText
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.core.ui.bindings.fields.setupDescriptions
import com.xm.zidonghua.core.ui.bindings.fields.setSupportingText
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogEventConfigBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionsDialog
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteEventWithAssociatedActionsDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.RuleConditionsDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.editRuleCondition
import com.xm.zidonghua.feature.smart.config.ui.condition.showRuleConditionPicker
import com.xm.zidonghua.feature.smart.config.ui.condition.RuleConditionsViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.ScreenConditionCreatorViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.brief.SmartActionsBriefViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.brief.showActionConfigDialog
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeSelectionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.InlineConditionEditor
import com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.executionPreview
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.triggerLimitSummary

import com.google.android.material.bottomsheet.BottomSheetDialog

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

class EventDialog(
    private val onConfigComplete: () -> Unit,
    private val onDelete: () -> Unit,
    private val onDismiss: () -> Unit,
    private var initialActionId: com.xm.zidonghua.core.base.identifier.Identifier? = null,
) : OverlayDialog(R.style.ScenarioConfigTheme) {

    /** View model for this dialog. */
    private val viewModel: EventDialogViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { eventDialogViewModel() },
    )

    private lateinit var viewBinding: DialogEventConfigBinding
    private val conditionsViewModel: RuleConditionsViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java, creator = { triggerConditionsViewModel() })
    private val screenCreator: ScreenConditionCreatorViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java, creator = { screenConditionCreatorViewModel() })
    private val actionsViewModel: SmartActionsBriefViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java, creator = { smartActionsBriefViewModel() })
    private lateinit var conditionCard: com.xm.zidonghua.feature.smart.config.ui.condition.ConditionSetCard
    private val inlineConditions by lazy { InlineConditionEditor(this,
        dagger.hilt.EntryPoints.get(context.applicationContext,
            com.xm.zidonghua.feature.smart.config.ui.recording.RecordingEntryPoint::class.java).editionRepository()) }
    private val executionFormState = ExecutionFormState()
    private lateinit var executionEditor: RuleExecutionEditor
    private lateinit var randomizationEditor: RuleRandomizationEditor
    private var openingDebug = false
    private var executionOptionsInitialized = false
    private var executionExpanded = false
    private var scrollPosition = 0
    private lateinit var timingHint: com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionTimingHint
    override fun onPause() {
        scrollPosition = viewBinding.configurationScroll.scrollY
        super.onPause()
    }
    override fun onResume() {
        super.onResume()
        initialActionId?.let { id ->
            initialActionId = null
            viewBinding.root.post {
                actionsViewModel.editionRepository.editionState.getEditedEventActions<com.xm.zidonghua.core.domain.model.action.Action>()
                    ?.firstOrNull { it.id == id }?.let { showActionConfigDialog(actionsViewModel,it) }
            }
        }
        if (::viewBinding.isInitialized) {
            viewBinding.actionsHeader.buttonRecordActions.visibility = if (com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) View.VISIBLE else View.GONE
            inlineConditions.resume { viewModel.getEditedRule()?.let { executionEditor.render(it.actionGroupRepetition, it.actions.size) } }
            viewBinding.configurationScroll.post { viewBinding.configurationScroll.scrollTo(0, scrollPosition) }
        }
    }

    override fun onCreateView(): ViewGroup {
        viewBinding = DialogEventConfigBinding.inflate(LayoutInflater.from(context)).apply {
            timingHint = com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionTimingHint(actionTimingHint, this@EventDialog, ::debounceUserInteraction, onLocate = { place ->
                val actions = actionsViewModel.editionRepository.editionState.getEditedEventActions<com.xm.zidonghua.core.domain.model.action.Action>().orEmpty()
                val action = actions.firstOrNull { it.id == (place.branch?.actionId ?: place.actionId) }
                if (action != null && place.ruleId == actionsViewModel.editionRepository.editionState.getEditedEvent()?.id) {
                    showActionConfigDialog(actionsViewModel, action); true
                } else false
            })
            executionEditor = RuleExecutionEditor(ruleExecution, groupIntervalSettings, executionFormState,
                { set, changed -> inlineConditions.card(set, ConditionPurpose.END, changed) },
                viewModel::setActionGroupRepetition, ::hideSoftInputOnFocusLoss)
            randomizationEditor = RuleRandomizationEditor(fieldRandomization, viewModel::setRandomization)
            executionOptionsContent.setTag(com.xm.zidonghua.core.ui.R.id.configuration_reveal, { setExecutionOptionsExpanded(true) })
            setupNavBar()
            setupEventProperties()
            setupActionCard()
            setupConditionsCard()
            if (executionOptionsInitialized) setExecutionOptionsExpanded(executionExpanded)
            actionsHeader.buttonManageActions.setDebouncedOnClickListener { showActionsOverlay() }
            actionsHeader.buttonAddActions.setDebouncedOnClickListener { showActionPicker() }
            buttonExecutionOptions.setDebouncedOnClickListener {
                setExecutionOptionsExpanded(executionOptionsContent.visibility != View.VISIBLE)
            }
        }

        return viewBinding.root
    }

    private fun DialogEventConfigBinding.setupNavBar() = layoutTopBar.apply {
        setButtonVisibility(DialogNavigationButton.SAVE, View.VISIBLE)
        setButtonVisibility(DialogNavigationButton.DELETE, View.VISIBLE)

        dialogTitle.setText(R.string.rule_title)
        buttonDebug.visibility = View.VISIBLE
        TooltipCompat.setTooltipText(buttonDebug, context.getString(R.string.toolbar_debug_rule))
        buttonDebug.setDebouncedOnClickListener { debugCurrentRule() }

        buttonDismiss.setDebouncedOnClickListener {
            back()
        }
        buttonSave.setDebouncedOnClickListener {
            if (viewModel.uiState.value?.canBeSaved == true) {
                onConfigComplete()
                super.back()
            }
        }

        buttonDelete.setDebouncedOnClickListener {
            onDeleteButtonClicked()
        }
    }

    private fun debugCurrentRule() {
        if (openingDebug || viewModel.uiState.value?.canBeSaved != true || viewModel.getDebugRule() == null) return
        openingDebug = true
        viewBinding.layoutTopBar.buttonDebug.isEnabled = false
        fun reset() {
            openingDebug = false
            viewBinding.layoutTopBar.buttonDebug.isEnabled = viewModel.uiState.value?.canBeSaved == true
        }
        withScreenCapture(onCancelled = ::reset) {
            val rule = viewModel.getDebugRule()
            reset()
            if (rule != null) overlayManager.navigateTo(context, RuleDebugOverlayMenu(editorRule = rule), hideCurrent = true)
        }
    }

    private fun DialogEventConfigBinding.setupEventProperties() {
        fieldRepeatCount.setupExecutionCount(R.string.ux_rule_trigger_limit,
            onCount = viewModel::setRepeatCount, onInfinite = viewModel::toggleInfiniteRepeat)
        fieldRepeatCount.setSupportingText(context.getString(R.string.ux_rule_trigger_hint))
        hideSoftInputOnFocusLoss(fieldRepeatCount.textField)
        fieldEventName.apply {
            setLabel(R.string.generic_name)
            setOnTextChangedListener { viewModel.setEventName(it.toString()) }
            textField.filters = arrayOf<InputFilter>(
                InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length))
            )
        }
        hideSoftInputOnFocusLoss(fieldEventName.textField)

        fieldIsEnabled.apply {
            setTitle(context.resources.getString(R.string.rule_enabled_on_start))
            setupDescriptions(
                listOf(
                    context.getString(R.string.rule_disabled_on_start_desc),
                    context.getString(R.string.rule_enabled_on_start_desc),
                )
            )
            setOnClickListener(viewModel::toggleEventState)
        }

        fieldKeepDetecting.apply {
            setTitle(context.resources.getString(R.string.rule_continue_title))
            setupDescriptions(
                listOf(
                    context.getString(R.string.rule_continue_off),
                    context.getString(R.string.rule_continue_on),
                )
            )
            setOnClickListener(viewModel::toggleKeepDetectingState)
        }

        fieldCooldownCheckbox.apply {
            setTitle(context.getString(R.string.ux_trigger_cooldown))
            setDescription(context.getString(R.string.ux_trigger_cooldown_hint))
            setOnClickListener(viewModel::toggleCooldownState)
        }

        editCooldownValue.apply {
            setLabel(R.string.field_event_cooldown_edit_label)
            textField.filters = arrayOf(com.xm.zidonghua.core.ui.utils.NumberInputFilter(Double::class))
            setOnTextChangedListener { viewModel.setCooldownInput(it.toString()) }
        }

        hideSoftInputOnFocusLoss(editCooldownValue.textField)
        dropdownCooldownTimeUnit.setItems(
            label = context.getString(R.string.dropdown_label_time_unit),
            items = listOf(
                TimeUnitDropDownItem.Milliseconds,
                TimeUnitDropDownItem.Seconds,
                TimeUnitDropDownItem.Minutes
            ),
            onItemSelected = { editCooldownValue.textField.clearFocus(); viewModel.setCooldownTimeUnit(it) },
        )

    }

    private fun DialogEventConfigBinding.setupConditionsCard() {
        conditionCard = com.xm.zidonghua.feature.smart.config.ui.condition.ConditionSetCard(conditionsCard,
            add = { debounceUserInteraction { showRuleConditionPicker(conditionsViewModel, screenCreator) } },
            edit = { index -> debounceUserInteraction { viewModel.getCondition(index)?.let { editRuleCondition(it, conditionsViewModel) } } },
            manage = { debounceUserInteraction { showImageConditionsBriefMenu() } },
            operatorChanged = viewModel::setConditionOperator)
    }

    private fun DialogEventConfigBinding.setupActionCard() {
        actionsHeader.buttonRecordActions.visibility = if (com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) View.VISIBLE else View.GONE
        androidx.appcompat.widget.TooltipCompat.setTooltipText(actionsHeader.buttonRecordActions, context.getString(R.string.recording_action))
        actionsHeader.buttonRecordActions.setOnClickListener { debounceUserInteraction {
            openInsertion(false, actionsViewModel.currentActionCount(), true)
        } }

        fieldActionsSelector.apply {
            setAdapter(
                EventChildrenCardsAdapter(
                    itemClickedListener = { index ->
                        viewModel.getAction(index)?.let { showActionConfigDialog(actionsViewModel, it) }
                    },
                ),
            )

            setOnClickListener { debounceUserInteraction { showActionsOverlay() } }
        }

        fieldEmptyActionsSelector.apply {
            fieldEmptyActionsSelector.apply {
                setTitle(context.getString(R.string.message_empty_action_list_title))
                setDescription(context.getString(R.string.message_empty_action_list_desc))
            }

            setOnClickListener { debounceUserInteraction { showActionPicker() } }
        }

        layoutActionsSelector.setOnClickListener { debounceUserInteraction { showActionsOverlay() } }
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        viewBinding.layoutTopBar.setDraftCompletion()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch { viewModel.isEditingEvent.collect(::onEventEditingStateChanged) }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::updateUiState) }
            }
        }
    }

    override fun back() {
        if (viewModel.hasUnsavedModifications()) {
            context.showCloseWithoutSavingDialog {
                onDismiss()
                super.back()
            }
            return
        }

        onDismiss()
        super.back()
    }

    private fun updateUiState(state: EventDialogUiState?) {
        state ?: return

        // Generic views
        viewBinding.apply {
            layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, state.canBeSaved)
            layoutTopBar.buttonDebug.isEnabled = state.canBeSaved && !openingDebug

            fieldEventName.setText(state.name)
            fieldEventName.setError(state.nameError)

            fieldIsEnabled.apply {
                setChecked(state.enabledOnStart)
                setDescription(if (state.enabledOnStart) 1 else 0)
            }

            viewBinding.fieldActionsSelector.setItems(state.actionsItems)
            timingHint.render(viewModel.getEditedRule()?.actions.orEmpty())
            val actionsIncomplete = state.actionsItems.isEmpty()
            actionsHeader.actionsTitle.setRequirementLabel(context.getString(R.string.product_section_count,
                context.getString(R.string.product_rule_actions), state.actionsItems.size), required = actionsIncomplete)
            actionsHeader.actionsTitle.setTextColor(com.google.android.material.color.MaterialColors.getColor(actionsHeader.actionsTitle,
                if (actionsIncomplete) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurface))
            cardActions.strokeColor = com.google.android.material.color.MaterialColors.getColor(cardActions,
                if (actionsIncomplete) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOutlineVariant)
            actionsHeader.buttonManageActions.text = if (state.actionsItems.size > 3)
                context.getString(R.string.product_manage_count, state.actionsItems.size)
                else context.getString(com.xm.zidonghua.core.ui.R.string.editor_action_manage)
            actionsHeader.buttonManageActions.contentDescription = context.getString(R.string.product_manage_count, state.actionsItems.size)
            actionsHeader.buttonManageActions.visibility = if(state.actionsItems.isEmpty()) View.GONE else View.VISIBLE
            if (state.actionsItems.isEmpty()) {
                fieldActionsSelector.root.visibility = View.GONE
                fieldEmptyActionsSelector.root.visibility = View.VISIBLE
                fieldEmptyActionsSelector.setError(true, required = false)

            } else {
                fieldActionsSelector.root.visibility = View.VISIBLE
                fieldEmptyActionsSelector.root.visibility = View.GONE
                fieldEmptyActionsSelector.setError(false, required = false)
            }
        }

        // Specific views
        when (state) {
            is EventDialogUiState.RuleEvent -> updateScreenEventUiState(state)
        }
    }

    private fun updateScreenEventUiState(uiState: EventDialogUiState.RuleEvent) {
        viewBinding.apply {
            updateExecutionSummary(uiState)
            randomizationEditor.render(uiState.randomize, uiState.sceneRandomize)
            conditionCard.render(uiState.imageConditionsItems, uiState.conditionOperator)
            fieldRepeatCount.updateExecutionCount(uiState.repeatCount, uiState.isRepeatInfinite)
            fieldKeepDetecting.root.visibility = if (uiState.hasScreenChecks) View.VISIBLE else View.GONE
            cooldownLayout.visibility = View.VISIBLE
            dividerCooldown.visibility = View.VISIBLE
            dividerKeepDetecting.visibility = fieldKeepDetecting.root.visibility

            fieldKeepDetecting.apply {
                setChecked(uiState.keepDetecting)
                setDescription(if (uiState.keepDetecting) 1 else 0)
            }

            fieldCooldownCheckbox.setChecked(uiState.cooldownEnabled)
            editCooldownValue.root.visibility = if (uiState.cooldownEnabled) View.VISIBLE else View.GONE
            dropdownCooldownTimeUnit.root.visibility = if (uiState.cooldownEnabled) View.VISIBLE else View.GONE
            cooldownHint.visibility = if (uiState.cooldownEnabled) View.VISIBLE else View.GONE
            editCooldownValue.textLayout.isEnabled = uiState.cooldownEnabled
            dropdownCooldownTimeUnit.textLayout.isEnabled = uiState.cooldownEnabled

            editCooldownValue.setText(uiState.cooldownValue, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            editCooldownValue.setError(R.string.config_duration_error, uiState.cooldownError)
            dropdownCooldownTimeUnit.setSelectedItem(uiState.cooldownUnit)



        }
    }


    private fun onEventEditingStateChanged(isEditingScenario: Boolean) {
        if (!isEditingScenario) {
            Log.e(TAG, "Closing EventDialog because there is no event edited")
            finish()
        }
    }

    private fun onDeleteButtonClicked() {
        if (viewModel.isEventHaveRelatedActions()) {
            context.showDeleteEventWithAssociatedActionsDialog {
                onDelete()
                super.back()
            }
            return
        }

        context.showDeleteConfirmationDialog {
            onDelete()
            super.back()
        }
    }

    private fun showImageConditionsBriefMenu(initialFocusedIndex: Int = 0) {
        overlayManager.navigateTo(
            context = context,
            newOverlay = RuleConditionsDialog(),
            hideCurrent = true,
        )
    }



    private fun showActionsOverlay() {
        overlayManager.navigateTo(
            context = context,
            newOverlay = ActionsDialog(),
            hideCurrent = true,
        )
    }

    private fun showActionPicker() {
        lifecycleScope.launch {
            val choices = actionsViewModel.actionTypeChoices.first { it.isNotEmpty() }
            overlayManager.navigateTo(context, ActionTypeSelectionDialog(choices, { choice ->
                showActionConfigDialog(actionsViewModel, actionsViewModel.createAction(context, choice))
            }))
        }
    }

    private fun setExecutionOptionsExpanded(expanded: Boolean) = viewBinding.apply {
        executionExpanded = expanded
        executionOptionsContent.visibility = if (expanded) View.VISIBLE else View.GONE
        executionSummary.visibility = if (!expanded && executionSummary.text.isNotBlank()) View.VISIBLE else View.GONE
        buttonExecutionOptions.setIconResource(if (expanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
        buttonExecutionOptions.contentDescription = context.getString(R.string.ux_more_settings) + ", " +
            context.getString(if (expanded) R.string.product_ui_collapse else R.string.product_ui_expand)
    }

    private fun updateExecutionSummary(state: EventDialogUiState.RuleEvent) = viewBinding.apply {
        val rule = viewModel.getEditedRule() ?: return@apply
        executionEditor.render(rule.actionGroupRepetition, rule.actions.size)
        executionPreview.text = rule.executionPreview(context)
        executionPreviewCard.visibility = if (rule.actionGroupRepetition.mode ==
            com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode.ONCE) View.GONE else View.VISIBLE
        if (!executionOptionsInitialized) {
            executionOptionsInitialized = true
            setExecutionOptionsExpanded(state.cooldownError || rule.actionGroupRepetition.checkIntervalMs !in 50L..60_000L || !state.isRepeatInfinite && state.repeatCount < 1)
        } else if (state.cooldownError || rule.actionGroupRepetition.checkIntervalMs !in 50L..60_000L) setExecutionOptionsExpanded(true)
        executionSummary.text = listOfNotNull(
            rule.triggerLimitSummary(context),
            context.getString(R.string.product_execution_disabled).takeIf { !state.enabledOnStart },
            when {
                state.cooldownError -> context.getString(R.string.config_interval_incomplete)
                state.cooldownEnabled -> context.getString(R.string.config_cooldown_summary, state.cooldownValue,
                    context.getString(state.cooldownUnit.title))
                else -> null
            },
            context.getString(R.string.product_execution_continue).takeIf { state.keepDetecting && state.hasScreenChecks },
            context.getString(if (state.randomize ?: state.sceneRandomize) R.string.rule_randomization_summary_on
                else R.string.rule_randomization_summary_off).takeIf { state.randomize != null || state.sceneRandomize },
        ).joinToString(" · ")
        executionSummary.visibility = if (!executionExpanded && executionSummary.text.isNotBlank()) View.VISIBLE else View.GONE
    }


}

private const val TAG = "EventDialog"
