package com.xm.zidonghua.feature.smart.config.ui.action.flow

import com.xm.zidonghua.core.ui.validation.validationError
import com.xm.zidonghua.core.ui.validation.setRequirementLabel
import com.xm.zidonghua.core.ui.validation.setRequiredField
import com.xm.zidonghua.core.ui.validation.setConfigurationIssue

import com.xm.zidonghua.core.ui.bindings.dialogs.setActionLabel
import com.xm.zidonghua.core.ui.bindings.dropdown.DropdownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems

import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.feature.smart.config.ui.common.setDraftCompletion
import com.xm.zidonghua.feature.smart.config.ui.common.optionsSummary
import com.xm.zidonghua.core.ui.utils.formatDuration
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.xm.zidonghua.core.ui.bindings.fields.setupExecutionCount
import com.xm.zidonghua.core.ui.bindings.fields.updateExecutionCount
import com.xm.zidonghua.core.ui.bindings.fields.setSupportingText
import com.xm.zidonghua.core.ui.bindings.fields.setChecked
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setError
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputWithCheckboxBinding
import com.xm.zidonghua.core.ui.databinding.IncludeFieldSwitchBinding
import com.xm.zidonghua.core.ui.databinding.IncludeFieldSelectorBinding
import com.xm.zidonghua.feature.smart.config.databinding.IncludeConfigurationOptionsBinding
import com.xm.zidonghua.feature.smart.config.ui.common.AdvancedOptions
import com.xm.zidonghua.feature.smart.config.ui.common.AdvancedOptionsState
import com.google.android.material.textfield.*
import com.google.android.material.textview.MaterialTextView
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.ui.bindings.dialogs.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogConfigActionFlowBinding
import com.xm.zidonghua.feature.smart.config.ui.action.OnActionConfigCompleteListener
import com.xm.zidonghua.feature.smart.config.ui.action.brief.ActionsDialog
import com.xm.zidonghua.feature.smart.config.ui.action.touch.TouchGestureEditor
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.recording.RecordingEntryPoint
import dagger.hilt.EntryPoints

/** Shared form shell, ordinary condition list and ordinary action list for unified flow actions. */
class FlowActionDialog(private val listener: OnActionConfigCompleteListener) : OverlayDialog(R.style.ScenarioConfigTheme) {
    private val entry by lazy { EntryPoints.get(context.applicationContext, RecordingEntryPoint::class.java) }
    private val edition get() = entry.editionRepository()
    private lateinit var binding: DialogConfigActionFlowBinding
    private lateinit var original: Action
    private lateinit var draft: Action
    private var touchEditor: TouchGestureEditor? = null
    private val conditionEditor by lazy { com.xm.zidonghua.feature.smart.config.ui.condition.InlineConditionEditor(this, edition) }
    private val durationStates = mutableMapOf<Int, com.xm.zidonghua.feature.smart.config.ui.common.DurationFieldState>()
    private val rawFields = mutableMapOf<Int, String>()
    private var scrollPosition = 0
    private var otherwiseVisible = false
    private val touchOptionsState = AdvancedOptionsState()
    private val waitOptionsState = AdvancedOptionsState()
    private var formTarget: LinearLayout? = null
    private var options: AdvancedOptions? = null
    private var optionsDescription: (() -> String)? = null
    private var touchEditorGeneration = 0L

    override fun onCreateView(): ViewGroup {
        if (!::original.isInitialized) {
            original = requireNotNull(edition.editionState.getEditedAction<Action>())
            draft = original.deepCopy()
            otherwiseVisible = (draft as? ConditionalActionGroup)?.elseActions?.isNotEmpty() == true
        }
        binding = DialogConfigActionFlowBinding.inflate(LayoutInflater.from(context))
        binding.layoutTopBar.apply {
            dialogTitle.setText(when (draft) { is Touch -> R.string.unified_touch_title; is WaitCondition -> R.string.unified_wait_title; else -> R.string.unified_branch_title })
            buttonDismiss.setDebouncedOnClickListener { back() }
            buttonDelete.visibility = View.VISIBLE
            buttonDelete.setDebouncedOnClickListener {
                context.showDeleteConfirmationDialog { listener.onDeleteClicked(); super.back() }
            }
            buttonSave.visibility = View.VISIBLE
            buttonSave.setActionLabel(R.string.config_finish)
            buttonSave.setDebouncedOnClickListener {
                if (touchEditor?.flushPending() == false || !draft.isComplete()) return@setDebouncedOnClickListener
                edition.updateEditedAction(draft)
                listener.onConfirmClicked(); super.back()
            }
        }
        render()
        return binding.root
    }
    override fun onDialogCreated(dialog: BottomSheetDialog) { binding.layoutTopBar.setDraftCompletion() }
    override fun onResume() { super.onResume(); if (::binding.isInitialized) conditionEditor.resume(::render) }
    override fun onPause() { scrollPosition = binding.formScroll.scrollY; touchEditor?.stopPreview(); super.onPause() }
    override fun onDestroy() { touchEditor?.stopPreview(); super.onDestroy() }
    override fun back() {
        if (draft != original) context.showCloseWithoutSavingDialog { listener.onDismissClicked(); super.back() }
        else { listener.onDismissClicked(); super.back() }
    }

    private fun update(action: Action) {
        draft = action
        edition.updateEditedAction(action)
        updateValidity()
        optionsDescription?.let { options?.render(it(), when (val current = draft) {
            is Touch -> !current.isRepeatConfigurationValid()
            is WaitCondition -> current.checkIntervalMs !in 50L..60_000L
            else -> false
        }) }
    }
    private fun updateValidity() = binding.layoutTopBar.setButtonEnabledState(DialogNavigationButton.SAVE, draft.isComplete())
    private fun params() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.resources.getDimensionPixelSize(R.dimen.configuration_form_spacing) }
    private fun form(): LinearLayout = formTarget ?: binding.form
    private fun label(id: Int) { form().addView(MaterialTextView(context).apply { setText(id); setTextAppearance(R.style.AppTheme_Type_BodyMedium) }, params()) }
    private fun field(label: Int, value: String, numeric: Boolean = false, changed: (String) -> Unit) {
        val layout = TextInputLayout(context).apply { hint = context.getString(label) }
        val text = TextInputEditText(layout.context).apply {
            isSingleLine = true
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
            else filters = arrayOf(android.text.InputFilter.LengthFilter(context.resources.getInteger(R.integer.name_max_length)))
            fun error(raw: String) { layout.validationError = when {
                numeric && raw.toIntOrNull() !in 1..MAX_REPEAT_COUNT -> context.getString(R.string.config_integer_range, "1", MAX_REPEAT_COUNT.toString())
                !numeric && raw.isBlank() -> context.getString(R.string.config_field_required)
                else -> null
            } }
            setText(rawFields[label] ?: value); error(text.toString())
            doAfterTextChanged { val raw = it?.toString().orEmpty(); rawFields[label] = raw; error(raw); changed(raw) }
        }
        layout.addView(text, LinearLayout.LayoutParams(-1, -2))
        layout.setRequiredField(true)
        form().addView(layout, params()); hideSoftInputOnFocusLoss(text)
    }
    private fun duration(title: Int, value: Long, range: LongRange, changed: (Long) -> Unit) {
        val state = durationStates.getOrPut(title) { com.xm.zidonghua.feature.smart.config.ui.common.DurationFieldState(value) }
        form().addView(com.xm.zidonghua.feature.smart.config.ui.common.durationField(context, title, state, range, changed, ::hideSoftInputOnFocusLoss), params())
    }
    private fun button(title: String, required: Boolean? = null, invalid: Boolean = false, click: () -> Unit) { form().addView(MaterialButton(context, null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = title
        if (required != null) setRequirementLabel(title, required && invalid, optional = !required)
        if (invalid) setTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError))
        setConfigurationIssue(title, invalid)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL; setOnClickListener { debounceUserInteraction(click) }
    }, params()) }
    private fun choice(label: Int, values: List<Int>, selected: Int, changed: (Int) -> Unit) {
        val layout = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle)
            .apply { hint = context.getString(label) }
        val input = MaterialAutoCompleteTextView(layout.context).apply {
            inputType = InputType.TYPE_NULL
            val items = values.map(::DropdownItem)
            setItems(items, { changed(items.indexOf(it)) })
            setText(context.getString(values[selected]), false)
        }
        layout.addView(input); form().addView(layout, params())
    }

    private fun render() {
        if (binding.form.childCount > 0) scrollPosition = binding.formScroll.scrollY
        touchEditorGeneration++
        touchEditor?.stopPreview(); touchEditor = null
        formTarget = null
        options = null
        optionsDescription = null
        binding.form.removeAllViews()
        field(R.string.generic_name, draft.name.orEmpty()) { update(draft.copyBase(name = it)) }
        when (val action = draft) {
            is Touch -> {
                val gesture = action.gesture
                if (gesture == null) {
                    label(R.string.unified_touch_desc)
                    if (com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context))
                        button(context.getString(R.string.unified_record_gesture), required = true, invalid = true) { recordTouch() }
                } else {
                    val generation = touchEditorGeneration
                    touchEditor = TouchGestureEditor(context, gesture,
                        { if (generation == touchEditorGeneration) update((draft as Touch).copy(gesture = it)) }, { debounceUserInteraction { recordTouch() } }, ::hideSoftInputOnFocusLoss,
                        com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context))
                    form().addView(touchEditor!!.createView(), params())
                }
                moreOptions(R.string.ux_more_settings, touchOptionsState, { (draft as Touch).optionsSummary(context) },
                    !action.isRepeatConfigurationValid()) {
                    val repeat = IncludeFieldTextInputWithCheckboxBinding.inflate(LayoutInflater.from(context))
                    repeat.setupExecutionCount(R.string.ux_single_action_repeat,
                        onCount = { count ->
                            update((draft as Touch).copy(repeatCount = count))
                            repeat.editTextFieldLayout.validationError = if (count in 1..MAX_REPEAT_COUNT) null
                                else context.getString(R.string.config_integer_range, "1", MAX_REPEAT_COUNT.toString())
                        },
                        onInfinite = {
                            update((draft as Touch).copy(isRepeatInfinite = !(draft as Touch).isRepeatInfinite))
                            render()
                        })
                    repeat.setSupportingText(context.getString(R.string.ux_single_action_repeat_hint))
                    repeat.updateExecutionCount(action.repeatCount, action.isRepeatInfinite)
                    form().addView(repeat.root, params())
                    hideSoftInputOnFocusLoss(repeat.textField)
                    duration(R.string.config_gesture_repeat_delay, action.repeatDelayMs, 0L..MAX_REPEAT_DELAY_MS) {
                        update((draft as Touch).copy(repeatDelayMs = it))
                    }
                    label(R.string.config_after_action_delay_hint)
                }
            }
            is WaitCondition -> {
                conditions(action.conditionSet) { update((draft as WaitCondition).copy(conditionSet = it)) }
                label(R.string.ux_wait_scope)
                duration(R.string.config_wait_limit, action.timeoutMs, 1L..86_400_000L) { update((draft as WaitCondition).copy(timeoutMs = it)) }
                choice(R.string.unified_timeout_behavior, listOf(R.string.unified_timeout_stop, R.string.unified_timeout_continue),
                    action.onTimeout.ordinal) { update((draft as WaitCondition).copy(onTimeout = WaitTimeoutBehavior.entries[it])) }
                moreOptions(R.string.ux_wait_advanced, waitOptionsState, {
                    formatDuration((draft as WaitCondition).checkIntervalMs)
                }, action.checkIntervalMs !in 50L..60_000L) {
                    duration(R.string.ux_wait_check_interval, action.checkIntervalMs, 50L..60_000L) {
                        update((draft as WaitCondition).copy(checkIntervalMs = it))
                    }
                }
            }
            is ConditionalActionGroup -> {
                conditions(action.conditionSet) { update((draft as ConditionalActionGroup).copy(conditionSet = it)) }
                label(R.string.ux_branch_scope)
                actionList(context.getString(R.string.unified_then_actions, action.thenActions.size),
                    invalid = action.thenActions.isEmpty()) { editBranch(false) }
                if (action.thenActions.isEmpty()) form().addView(MaterialTextView(context).apply {
                    setText(R.string.config_branch_actions_required)
                    setTextAppearance(R.style.AppTheme_Type_BodySmall)
                    setTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError))
                }, params())
                switch(R.string.unified_otherwise, otherwiseVisible) { checked ->
                    otherwiseVisible = checked
                    if (!checked) update((draft as ConditionalActionGroup).copy(elseActions = emptyList()))
                    render()
                }
                if (otherwiseVisible) actionList(context.getString(R.string.unified_else_actions, action.elseActions.size)) { editBranch(true) }
                label(R.string.unified_branch_single_level)
            }
            else -> error("Unsupported flow editor action")
        }
        updateValidity()
        binding.formScroll.post { binding.formScroll.scrollTo(0, scrollPosition) }
    }

    private fun actionList(title: String, invalid: Boolean = false, click: () -> Unit) {
        val field = IncludeFieldSelectorBinding.inflate(LayoutInflater.from(context))
        field.setTitle(title)
        field.setError(invalid)
        field.setOnClickListener { debounceUserInteraction(click) }
        form().addView(field.root, params())
    }

    private fun moreOptions(title: Int, state: AdvancedOptionsState, summary: () -> String, invalid: Boolean, build: () -> Unit) {
        val section = IncludeConfigurationOptionsBinding.inflate(LayoutInflater.from(context))
        section.buttonMoreOptions.setText(title)
        form().addView(section.root, params())
        options = AdvancedOptions(section.buttonMoreOptions, section.optionsSummary, section.advancedContent, state)
        optionsDescription = summary
        val previous = formTarget
        formTarget = section.advancedContent
        build()
        formTarget = previous
        options?.render(summary(), invalid)
    }

    private fun switch(title: Int, checked: Boolean, changed: (Boolean) -> Unit) {
        val field = IncludeFieldSwitchBinding.inflate(LayoutInflater.from(context))
        field.setTitle(context.getString(title))
        field.setChecked(checked)
        field.setOnClickListener { changed(!checked) }
        form().addView(field.root, params())
    }
    private fun recordTouch() {
        if (!com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) return
        overlayManager.navigateTo(context, entry.recordingUi().touchRecorder { gesture -> update((draft as Touch).copy(gesture = gesture, referenceWidth = displayConfigManager.displayConfig.sizePx.x, referenceHeight = displayConfigManager.displayConfig.sizePx.y)); render() }, hideCurrent = true)
    }
    private fun conditions(set: ConditionSet, changed: (ConditionSet) -> Unit) {
        form().addView(conditionEditor.card(set, if (draft is WaitCondition) com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose.WAIT else com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose.BRANCH) { changed(it); render() }, params())
    }

    private fun editBranch(otherwise: Boolean) {
        val group = draft as ConditionalActionGroup
        val owner = requireNotNull(edition.editionState.getEditedEvent())
        edition.pushInlineEditor(owner.copy(conditions = if (otherwise) emptyList() else group.conditionSet.conditions,
            conditionOperator = group.conditionSet.operator, actions = if (otherwise) group.elseActions else group.thenActions), com.xm.zidonghua.core.domain.timing.TimingBranch(group.id, otherwise))
        overlayManager.navigateTo(context, ActionsDialog(onClosed = {
            if (edition.isInlineEditor) {
                val result = edition.popInlineEditor()
                update(if (otherwise) (draft as ConditionalActionGroup).copy(elseActions = result.actions)
                    else (draft as ConditionalActionGroup).copy(thenActions = result.actions))
            }
        }, title = if (otherwise) R.string.ux_else_actions_title else R.string.ux_then_actions_title), hideCurrent = true)
    }
}
