package com.xm.zidonghua.feature.smart.config.ui.debug

import com.xm.zidonghua.core.common.overlays.menu.MenuItemHelp
import com.xm.zidonghua.core.common.overlays.R as HelpR
import android.view.View
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import android.util.Size
import android.content.res.Configuration
import androidx.lifecycle.lifecycleScope
import androidx.core.view.isVisible
import com.xm.zidonghua.core.base.isStopScenarioKey
import com.xm.zidonghua.core.ui.bindings.fitToViewport
import com.xm.zidonghua.core.ui.bindings.stepDebugMenuWidth
import com.xm.zidonghua.core.ui.menus.OverflowMenuAction
import com.xm.zidonghua.core.ui.menus.showOverflowMenu
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.RepeatableGesture
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.Swipe
import com.xm.zidonghua.core.domain.model.action.SetText
import com.xm.zidonghua.core.domain.model.action.SystemAction
import com.xm.zidonghua.core.processing.domain.RuleDebugEdit
import com.xm.zidonghua.core.processing.domain.RuleDebugPhase
import com.xm.zidonghua.core.processing.domain.RuleDebugState
import com.xm.zidonghua.core.processing.domain.RuleDebugMode
import com.xm.zidonghua.core.processing.domain.RuleDebugSkipReason
import com.xm.zidonghua.core.processing.domain.RuleDebugResult
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.OverlayRuleDebugBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.action.brief.showActionConfigDialog
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeSelectionDialog
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getActionDescription
import com.xm.zidonghua.feature.smart.config.ui.common.model.event.endConditionsSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.combine
import com.xm.zidonghua.core.base.identifier.Identifier

internal class RuleDebugOverlayMenu(private val editorRule: com.xm.zidonghua.core.domain.model.event.RuleEvent? = null) : OverlayMenu(theme = R.style.ScenarioConfigTheme) {
    private val viewModel: RuleDebugViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java, creator = { ruleDebugViewModelFactory().create(editorRule) })
    private lateinit var binding: OverlayRuleDebugBinding
    private var collector: Job? = null
    private var finishing = false
    private var editionFinished = false
    private var exitDialogShown = false

    override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup {
        binding = OverlayRuleDebugBinding.inflate(layoutInflater)
        binding.layoutStepPreview.btnStepAction.setOnClickListener { viewModel.next() }
        binding.layoutStepPreview.btnStepEdit.setOnClickListener { edit(RuleDebugEdit.CURRENT) }
        binding.layoutStepPreview.btnStepInsertBefore.setOnClickListener { edit(RuleDebugEdit.BEFORE) }
        binding.layoutStepPreview.btnStepInsertAfter.setOnClickListener { edit(RuleDebugEdit.AFTER) }
        binding.layoutStepPreview.btnStepMore.setOnClickListener { showOptions() }
        binding.layoutStepPreview.textStepError.setOnClickListener {
            if (!viewModel.state.value.busy) showResults(currentRuleOnly = true)
        }
        binding.btnStop.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && viewModel.state.value.busy) {
                // Cancel a long wait immediately while preserving the current cursor.
                viewModel.interruptStep()
                back()
                true
            } else finishing
        }
        render(viewModel.state.value)
        return binding.root
    }

    private fun resizePanel() {
        val screen = displayConfigManager.displayConfig
        binding.layoutStepPreview.fitToViewport(
            screen.sizePx.x - screen.safeDrawingInsets.left - screen.safeDrawingInsets.right,
            screen.sizePx.y - screen.safeDrawingInsets.top - screen.safeDrawingInsets.bottom,
            binding.menuItems.stepDebugMenuWidth(screen.orientation == Configuration.ORIENTATION_LANDSCAPE),
        )
    }

    override fun getWindowMaximumSize(backgroundView: ViewGroup): Size {
        resizePanel()
        return super.getWindowMaximumSize(backgroundView)
    }

    override fun onOrientationChanged() { resizePanel(); super.onOrientationChanged() }

    override fun onStart() {
        viewModel.start(context)
        collector = lifecycleScope.launch {
            combine(viewModel.state, viewModel.sceneNamesForDisplay) { state, names -> state to names }
                .collect { (state, names) -> render(state, names) }
        }
    }
    override fun onStop() { collector?.cancel(); collector = null }
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            kotlinx.coroutines.yield()
            if (lifecycle.currentState == androidx.lifecycle.Lifecycle.State.RESUMED && viewModel.state.value.editing)
                viewModel.dismissEditedAction()
        }
    }
    override fun onDestroy() {
        if (!isRecreatingView) {
            viewModel.stop()
            if (!editionFinished) viewModel.discardEdition()
        }
        super.onDestroy()
    }
    override fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
        R.id.btn_stop -> menuHelp(view, HelpR.string.menu_help_rule_stop)
        com.xm.zidonghua.core.ui.R.id.btn_step_action -> menuHelp(view, HelpR.string.menu_help_rule_step)
        com.xm.zidonghua.core.ui.R.id.btn_step_more -> menuHelp(view, HelpR.string.menu_help_rule_more)
        com.xm.zidonghua.core.ui.R.id.text_step_error -> menuHelp(view,
            HelpR.string.menu_help_rule_failure, HelpR.string.menu_help_rule_failure_name)
        else -> super.menuItemHelp(view)
    }

    override fun onMenuItemClicked(viewId: Int) { if (viewId == R.id.btn_stop) back() }
    override fun back() {
        if (finishing || exitDialogShown) return
        if (viewModel.isEditorScope) { finishEdition(true); return }
        if (!viewModel.hasChanges()) { finishEdition(false); return }
        exitDialogShown = true
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.rule_debug_save_title)
            .setMessage(R.string.rule_debug_save_message)
            .setPositiveButton(R.string.rule_debug_save) { _, _ -> finishEdition(true) }
            .setNegativeButton(R.string.rule_debug_discard) { _, _ -> finishEdition(false) }
            .setNeutralButton(android.R.string.cancel, null)
            .setOnDismissListener { exitDialogShown = false }
            .create().showAsOverlay()
    }

    private fun finishEdition(save: Boolean) {
        if (finishing) return
        finishing = true
        viewModel.stop()
        setMenuTouchable(false)
        lifecycleScope.launch {
            val success = try { withContext(Dispatchers.IO) { viewModel.finishEdition(save) } }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) { false }
            if (success) {
                editionFinished = true
                super@RuleDebugOverlayMenu.back()
            } else {
                finishing = false
                setMenuTouchable(true)
                android.widget.Toast.makeText(context, R.string.error_dialog_message_scenario_saving, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    override fun onKeyEvent(keyEvent: KeyEvent): Boolean {
        if (!keyEvent.isStopScenarioKey()) return false
        if (keyEvent.action == KeyEvent.ACTION_DOWN) { viewModel.interruptStep(); back() }
        return true
    }

    private fun edit(mode: RuleDebugEdit) {
        if (!viewModel.beginEdit(mode)) return
        if (mode == RuleDebugEdit.CURRENT) {
            showActionConfigDialog(viewModel, checkNotNull(viewModel.state.value.editAction))
        } else overlayManager.navigateTo(context, ActionTypeSelectionDialog(
            choices = viewModel.getActionTypeChoices(),
            onChoiceSelectedListener = { choice -> showActionConfigDialog(viewModel, viewModel.createAction(context, choice)) },
            onCancelledListener = { viewModel.dismissEditedAction() },
        ), hideCurrent = true)
    }

    private fun render(state: RuleDebugState, sceneNames: Map<Identifier, String> = emptyMap()) {
        // Keep Stop/Move accessible while preventing the large result panel from covering
        // the image/OCR area. The engine allows 250 ms for the confirmation touch to settle.
        binding.layoutStepPreview.root.isVisible = !state.needsUnobstructedScreen
        if (finishing) return
        binding.layoutStepPreview.apply {
            val launchNotice = state.history.lastOrNull()?.launchNotice
            val sequential = state.mode == RuleDebugMode.SEQUENCE
            textMode.text = if (sequential && state.sceneRoundCount != null) {
                if (state.sceneRoundCount == 0) context.getString(R.string.scene_round_progress_unlimited, state.sceneRound)
                else context.getString(R.string.scene_round_progress, state.sceneRound, state.sceneRoundCount)
            } else if (sequential) context.getString(R.string.rule_debug_sequence_round, state.round)
                else context.getString(R.string.rule_debug_single)
            textStatus.text = when {
                state.error != null -> context.getString(R.string.rule_debug_failed_status)
                state.phase == RuleDebugPhase.STOPPED -> context.getString(R.string.rule_debug_stopped)
                !state.initialized -> context.getString(R.string.rule_debug_initializing)
                state.busy -> context.getString(R.string.rule_debug_running)
                launchNotice != null && state.phase in setOf(RuleDebugPhase.COMPLETED, RuleDebugPhase.NEXT_RULE,
                    RuleDebugPhase.ROUND_COMPLETED) -> context.getString(R.string.launch_diagnostic_dispatched_status)
                state.phase == RuleDebugPhase.COMPLETED -> context.getString(if (sequential)
                    R.string.rule_debug_all_completed else R.string.rule_debug_completed)
                state.phase == RuleDebugPhase.ROUND_COMPLETED -> context.getString(if (state.pendingSceneRound)
                    R.string.rule_debug_round_completed else R.string.scene_round_waiting)
                state.skipReason != null -> skipDescription(checkNotNull(state.skipReason))
                state.conditionsFulfilled == false -> context.getString(R.string.rule_debug_unmet)
                state.phase == RuleDebugPhase.NEXT_RULE -> context.getString(R.string.rule_debug_rule_completed)
                else -> context.getString(R.string.rule_debug_waiting)
            }
            val action = state.editAction
            textStepName.text = if (sequential) context.getString(R.string.rule_debug_rule_progress,
                state.ruleIndex + 1, state.ruleCount, state.event.name)
            else if (action != null)
                context.getString(R.string.step_debug_step_title, state.editActionIndex + 1, state.event.actions.size, action.name)
            else state.event.name
            textStepDetail.text = when (state.phase) {
                RuleDebugPhase.GROUP_CONDITION -> context.getString(R.string.ux_debug_end_check, state.event.endConditionsSummary(context))
                RuleDebugPhase.CONDITIONS -> context.getString(if (state.event.conditions.isEmpty())
                    R.string.rule_debug_no_conditions else if (state.event.conditionOperator == AND)
                    R.string.rule_debug_all_conditions else R.string.rule_debug_any_condition)
                RuleDebugPhase.ACTIONS -> buildString {
                    if (state.event.actionGroupRepetition.mode != com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode.ONCE) {
                        append(if (state.event.actionGroupRepetition.mode == com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode.COUNT)
                            context.getString(R.string.ux_debug_group_count, state.groupIteration, state.event.actionGroupRepetition.count)
                            else context.getString(R.string.ux_debug_group_until, state.groupIteration)); append('\n')
                    }
                    if (state.branchSelection != null && state.branchIndex >= 0) {
                        append(context.getString(if (state.branchSelection == true) R.string.unified_debug_branch_true else R.string.unified_debug_branch_false, state.branchIndex + 1)); append('\n')
                    }
                    if (sequential && action != null) {
                        append(context.getString(R.string.step_debug_step_title, state.actionIndex + 1,
                            state.event.actions.size, action.name)); append('\n')
                    }
                    action?.let { append(it.getActionDescription(context, state.event, false, sceneNames)) }
                    if (action is RepeatableGesture) {
                        append(" • "); append(context.getString(R.string.ux_debug_single_action, state.repetition.toString(),
                            if (action.isRepeatInfinite) "∞" else action.repeatCount.toString()))
                    }
                    if (action is RunScene) { append(" • "); append(context.getString(R.string.rule_debug_scene)) }
                }
                else -> if (action != null) buildString {
                    append(context.getString(R.string.step_debug_completed_step, state.editActionIndex + 1,
                        state.event.actions.size, action.name))
                    append('\n'); append(action.getActionDescription(context, state.event, false, sceneNames))
                } else ""
            }
            val failedCondition = if (!state.busy && state.conditionsFulfilled == false)
                state.conditions.firstOrNull { !it.isFulfilled } else null
            textStepError.isVisible = state.error != null || failedCondition != null || launchNotice != null
            textStepError.setTextColor(com.google.android.material.color.MaterialColors.getColor(textStepError,
                if (state.error == null && failedCondition == null && launchNotice != null)
                    com.google.android.material.R.attr.colorOnSurfaceVariant else androidx.appcompat.R.attr.colorError))
            textStepError.text = when {
                state.error != null -> context.getString(R.string.rule_debug_failed, state.error)
                failedCondition != null -> buildString {
                    append(when (failedCondition) {
                        is ProcessedConditionResult.Screen -> failedCondition.condition.name
                        is ProcessedConditionResult.Trigger -> failedCondition.condition.name
                    }); append(": ")
                    append(failedCondition.debugExplanation(context).lineSequence().take(2).joinToString("\n"))
                }
                launchNotice != null -> context.getString(R.string.launch_diagnostic_pending_notice)
                else -> ""
            }.let { if (it.isEmpty()) it else it + "\n" + context.getString(R.string.condition_debug_tap_details) }
            btnStepAction.setText(when {
                state.busy -> R.string.step_debug_running
                state.error != null -> R.string.step_debug_retry
                state.phase == RuleDebugPhase.NEXT_RULE -> if (state.ruleIndex + 1 < state.ruleCount)
                    R.string.rule_debug_next_rule else R.string.rule_debug_finish_round
                state.phase == RuleDebugPhase.ROUND_COMPLETED -> if (state.sceneRoundCount != null && !state.pendingSceneRound)
                    R.string.scene_scan_continue else R.string.rule_debug_next_round
                state.phase == RuleDebugPhase.CONDITIONS || state.phase == RuleDebugPhase.GROUP_CONDITION -> R.string.rule_debug_check
                state.phase == RuleDebugPhase.COMPLETED -> R.string.step_debug_done
                else -> R.string.step_debug_execute
            })
            // Keep both rows stable, with unavailable actions disabled.
            setMenuItemViewEnabled(btnStepAction, state.canStep)
            setMenuItemViewEnabled(btnStepEdit, state.canEdit)
            setMenuItemViewEnabled(btnStepInsertBefore, state.canEdit)
            setMenuItemViewEnabled(btnStepInsertAfter, state.canEdit)
            setMenuItemViewEnabled(btnStepMore, state.initialized && !state.busy && !state.editing && !finishing)
        }
        resizePanel()
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            refreshMenuWindowSize()
            // Keep status and the pending step visible throughout execution. Only input actions
            // need to pass through the window; waits and condition checks retain Stop and Move.
            setMenuTouchable(!state.needsInputPassthrough && !finishing)
        }
    }

    private fun showOptions() {
        if (!binding.layoutStepPreview.btnStepMore.isEnabled) return
        binding.layoutStepPreview.btnStepMore.showOverflowMenu(buildList {
            if (!viewModel.isEditorScope) add(OverflowMenuAction(R.string.rule_debug_single) { showSingleRuleSelection() })
            if (!viewModel.isEditorScope && viewModel.state.value.mode == RuleDebugMode.SINGLE) {
                add(OverflowMenuAction(R.string.rule_debug_sequence_restart) { viewModel.selectSequence() })
            }
            add(OverflowMenuAction(R.string.rule_debug_results) { showResults() })
            add(OverflowMenuAction(R.string.rule_debug_help) {
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.rule_debug_help)
                    .setMessage(R.string.rule_debug_hint)
                    .setPositiveButton(android.R.string.ok, null)
                    .create().showAsOverlay()
            })
        })
    }

    private fun showResults(currentRuleOnly: Boolean = false) {
        val state = viewModel.state.value
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.rule_debug_results)
            .setMessage(resultsText(if (currentRuleOnly) state.copy(results = emptyList()) else state))
            .setPositiveButton(android.R.string.ok, null)
            .create().showAsOverlay()
    }

    private fun showSingleRuleSelection() {
        val rules = viewModel.getDebugRules()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.rule_debug_select)
            .setItems(rules.map { it.name }.toTypedArray()) { _, index -> viewModel.selectSingleRule(rules[index]) }
            .setNegativeButton(android.R.string.cancel, null)
            .create().showAsOverlay()
    }

    private fun skipDescription(reason: RuleDebugSkipReason): String = context.getString(when (reason) {
        RuleDebugSkipReason.DISABLED -> R.string.rule_debug_skip_disabled
        RuleDebugSkipReason.COOLDOWN -> R.string.rule_debug_skip_cooldown
        RuleDebugSkipReason.LIMIT -> R.string.rule_debug_skip_limit
    })

    private fun resultsText(state: RuleDebugState): String = buildString {
        val current = RuleDebugResult(state.event, state.conditions, state.conditionsFulfilled, state.skipReason, state.history)
        val results = if (state.conditionsFulfilled != null || state.skipReason != null || state.history.isNotEmpty())
            state.results.filterNot { it.event.id == state.event.id } + current else state.results
        if (results.isNotEmpty()) {
            results.sortedBy { it.event.priority }.forEach { result ->
                if (isNotEmpty()) append("\n\n")
                append(result.event.name); append('\n')
                result.skipped?.let { append(skipDescription(it)); append('\n') }
                appendRuleResults(result.conditions, result.actions)
            }
        } else appendRuleResults(state.conditions, state.history)
        if (state.error != null) { append('\n'); append(state.error) }
    }.trimEnd().ifEmpty { context.getString(R.string.rule_debug_no_results) }

    private fun StringBuilder.appendRuleResults(conditions: List<ProcessedConditionResult>,
        history: List<com.xm.zidonghua.core.processing.domain.RuleDebugActionResult>) {
        if (conditions.isNotEmpty()) {
            append(context.getString(R.string.rule_debug_conditions)); append('\n')
            conditions.forEach { result ->
                val name = when (result) {
                    is ProcessedConditionResult.Screen -> result.condition.name
                    is ProcessedConditionResult.Trigger -> result.condition.name
                }
                append(if (result.isFulfilled) "✓ " else "○ "); append(name); append('\n')
                append(result.debugExplanation(context)); append('\n'); append('\n')
            }
        }
        if (history.isNotEmpty()) {
            append(context.getString(R.string.condition_debug_action_results)); append('\n')
            history.forEach { result ->
                append(if (result.error != null) "! " else if (result.launchNotice != null) "? " else "✓ "); append(result.action.name)
                if (result.action is RepeatableGesture) append(" ×${result.repetition}")
                result.error?.let { append(": "); append(it) }
                result.launchNotice?.let { append(": "); append(context.getString(R.string.launch_diagnostic_pending_notice)) }
                append('\n')
            }
        }
    }
}

internal val RuleDebugState.needsInputPassthrough: Boolean
    get() = busy && phase == RuleDebugPhase.ACTIONS && when (currentAction) {
        is Touch, is Click, is Swipe, is SetText, is SystemAction, is RunScene -> true
        else -> false
    }

internal val RuleDebugState.needsUnobstructedScreen: Boolean
    get() = busy && (phase == RuleDebugPhase.CONDITIONS && event.conditions.any { it is ScreenCondition } ||
        phase == RuleDebugPhase.GROUP_CONDITION && event.actionGroupRepetition.endConditions.conditions.any { it is ScreenCondition } ||
        phase == RuleDebugPhase.ACTIONS && (currentAction is RunScene || currentAction?.allConditions()?.any { it is ScreenCondition } == true))
