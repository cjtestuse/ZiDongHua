package com.xm.zidonghua.feature.smart.config.ui.action.brief

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.timing.*
import com.xm.zidonghua.core.ui.bindings.dialogs.setBackNavigation
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.*
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.TimingWorkspace
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeChoice
import kotlinx.coroutines.launch

internal fun timingTitle(reason: TimingReason): Int = when (reason) {
    TimingReason.SCENE_ROUND_MISSING_WAIT -> R.string.scene_round_boundary
    TimingReason.SCENE_ROUND_MAY_NOT_END -> R.string.scene_unbounded_rule_warning
    TimingReason.MISSING_WAIT -> R.string.timing_review_missing_wait
    TimingReason.RULE_CONDITION_MAY_SKIP -> R.string.timing_review_rule_condition_may_skip
    TimingReason.CONDITION_MAY_PASS_IMMEDIATELY -> R.string.timing_review_condition_may_pass_immediately
    TimingReason.WAIT_CAN_TIMEOUT -> R.string.timing_review_wait_can_timeout
    TimingReason.STALE_POSITION -> R.string.timing_review_stale_position
    TimingReason.FIXED_BUFFER -> R.string.timing_review_fixed_buffer
    TimingReason.SCREEN_GATE -> R.string.timing_review_screen_gate
    TimingReason.NAVIGATION_BARRIER -> R.string.timing_review_navigation_barrier
    TimingReason.CONTINUOUS -> R.string.timing_review_confirmed
    TimingReason.INVALID_REFERENCE -> R.string.timing_review_invalid_reference
    TimingReason.RECURSIVE_CALL -> R.string.timing_review_recursive_call
    TimingReason.INCOMPLETE_CONFIGURATION -> R.string.timing_review_incomplete_configuration
    TimingReason.ANALYSIS_LIMIT -> R.string.timing_review_analysis_limit
    TimingReason.STALE_FRAME -> R.string.timing_review_stale_frame
}
internal fun timingExplanation(reason: TimingReason): Int = when (reason) {
    TimingReason.SCENE_ROUND_MISSING_WAIT -> R.string.scene_round_boundary_body
    TimingReason.SCENE_ROUND_MAY_NOT_END -> R.string.scene_unbounded_rule_warning
    TimingReason.MISSING_WAIT -> R.string.timing_review_missing_wait_body
    TimingReason.RULE_CONDITION_MAY_SKIP -> R.string.timing_review_rule_condition_may_skip_body
    TimingReason.CONDITION_MAY_PASS_IMMEDIATELY -> R.string.timing_review_condition_may_pass_immediately_body
    TimingReason.WAIT_CAN_TIMEOUT -> R.string.timing_review_wait_can_timeout_body
    TimingReason.STALE_POSITION -> R.string.timing_review_stale_position_body
    TimingReason.FIXED_BUFFER -> R.string.timing_review_fixed_buffer_body
    TimingReason.SCREEN_GATE -> R.string.timing_review_screen_gate_body
    TimingReason.NAVIGATION_BARRIER -> R.string.timing_review_navigation_barrier_body
    TimingReason.CONTINUOUS -> R.string.timing_review_continuous_body
    TimingReason.INVALID_REFERENCE -> R.string.timing_review_invalid_reference_body
    TimingReason.RECURSIVE_CALL -> R.string.timing_review_recursive_call_body
    TimingReason.INCOMPLETE_CONFIGURATION -> R.string.timing_review_incomplete_configuration_body
    TimingReason.ANALYSIS_LIMIT -> R.string.timing_review_analysis_limit_body
    TimingReason.STALE_FRAME -> R.string.timing_review_stale_frame_body
}
internal fun ConfigurationTimingSnapshot.location(context: Context, place: TimingPlace): String {
    val scene = scenes[place.sceneId] ?: return context.getString(R.string.productivity_run_removed)
    val rules = scene.rules.sortedBy { it.priority }
    val rule = rules.firstOrNull { it.id == place.ruleId }
    val action = scene.actionAt(place)
    return listOfNotNull(scene.scenario.name, rule?.let { "${rules.indexOf(it) + 1}. ${it.name}" },
        place.branch?.let { context.getString(if (it.otherwise) R.string.config_gap_else else R.string.config_gap_then) },
        action?.let { "${it.priority + 1}. ${it.name.orEmpty()}" }).joinToString(" › ")
}
internal fun TimingPlace.rootPlace(): TimingPlace = calls.firstOrNull()?.let {
    TimingPlace(it.sceneId, it.ruleId, it.actionId, it.branch)
} ?: this

internal class TimingReviewDialog(private val edition: EditionRepository,
    private val locate: ((TimingPlace) -> Boolean)?) : OverlayDialog(R.style.ScenarioConfigTheme) {
    private lateinit var binding: DialogTimingReviewBinding
    private var undoBusy = false
    private val rows = object : ListAdapter<Pair<TimingFinding, TimingWorkspace.Result>, TimingRow>(object : DiffUtil.ItemCallback<Pair<TimingFinding, TimingWorkspace.Result>>() {
        override fun areItemsTheSame(old: Pair<TimingFinding, TimingWorkspace.Result>, new: Pair<TimingFinding, TimingWorkspace.Result>) = old.first.key == new.first.key
        override fun areContentsTheSame(old: Pair<TimingFinding, TimingWorkspace.Result>, new: Pair<TimingFinding, TimingWorkspace.Result>) = old.first == new.first && old.second.report.revision == new.second.report.revision &&
            (old.first.key in old.second.ignored) == (new.first.key in new.second.ignored)
    }) {
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = TimingRow(ItemTimingFindingBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun onBindViewHolder(holder: TimingRow, position: Int) {
            val (finding, result) = getItem(position)
            holder.binding.apply {
                val pending = finding.requiresReview && finding.key !in result.ignored
                val color = com.google.android.material.color.MaterialColors.getColor(root, when {
                    pending && finding.level == TimingLevel.CONFIGURATION -> androidx.appcompat.R.attr.colorError
                    pending -> com.xm.zidonghua.core.ui.R.attr.colorOnWarningContainer
                    else -> com.google.android.material.R.attr.colorOnSurfaceVariant
                })
                timingItemTitle.setTextColor(color)
                timingItemIcon.setImageResource(if (pending) R.drawable.ic_warning else R.drawable.ic_confirm)
                timingItemIcon.imageTintList = android.content.res.ColorStateList.valueOf(color)
                timingItemTitle.text = context.getString(if (finding.key in result.ignored) R.string.timing_review_confirmed else timingTitle(finding.reason))
                timingItemLocation.text = result.snapshot.location(context, finding.target)
                root.setOnClickListener { debounceUserInteraction {
                    overlayManager.navigateTo(context, TimingFindingDialog(edition, result, finding) { place ->
                        // Both review overlays close before opening an editor on their parent.
                        backAndThen { if (locate?.invoke(place) != true) Toast.makeText(context, R.string.timing_review_return_rules, Toast.LENGTH_LONG).show() }
                    }, hideCurrent = true)
                } }
            }
        }
    }
    override fun onCreateView(): ViewGroup {
        binding = DialogTimingReviewBinding.inflate(LayoutInflater.from(context))
        binding.layoutTopBar.apply { setBackNavigation(); dialogTitle.setText(R.string.timing_review_title)
            buttonDismiss.setDebouncedOnClickListener { back() } }
        binding.timingList.adapter = rows
        binding.timingUndo.setOnClickListener { debounceUserInteraction {
            if (!undoBusy) lifecycleScope.launch {
                undoBusy = true; binding.timingUndo.isEnabled = false
                try { showResult(edition.timingWorkspace.undoLast(), undone = true) }
                finally { undoBusy = false; binding.timingUndo.isEnabled = edition.timingWorkspace.canUndo.value }
            }
        } }
        return binding.root
    }
    override fun onDialogCreated(dialog: BottomSheetDialog) {
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { edition.timingWorkspace.result.collect { result ->
                binding.timingSummary.text = if (result == null) context.getString(R.string.timing_review_loading)
                    else if (result.pending.isEmpty()) context.getString(R.string.timing_review_empty)
                    else context.getString(R.string.timing_review_count, result.pending.size) + "\n" + context.getString(R.string.timing_review_scope)
                rows.submitList(result?.report?.findings?.sortedBy { if (it.requiresReview && it.key !in result.ignored) 0 else 1 }?.map { it to result }.orEmpty())
            } }
            launch { edition.timingWorkspace.canUndo.collect { binding.timingUndo.isEnabled = it && !undoBusy } }
        } }
    }
    private class TimingRow(val binding: ItemTimingFindingBinding) : RecyclerView.ViewHolder(binding.root)
}

internal class TimingFindingDialog(private val edition: EditionRepository, private val result: TimingWorkspace.Result,
    private val finding: TimingFinding, private val locate: (TimingPlace) -> Unit) : OverlayDialog(R.style.ScenarioConfigTheme) {
    private lateinit var binding: DialogTimingFindingBinding
    private var busy = false
    private var waitingForApply: Action? = null
    private var releaseEditorOnResume = false
    override fun onCreateView(): ViewGroup {
        binding = DialogTimingFindingBinding.inflate(LayoutInflater.from(context))
        binding.layoutTopBar.apply { setBackNavigation(); dialogTitle.setText(timingTitle(finding.reason)); buttonDismiss.setDebouncedOnClickListener { back() } }
        text(context.getString(timingExplanation(finding.reason)))
        text(context.getString(R.string.timing_review_location, result.snapshot.location(context, finding.target)))
        if (finding.sources.isNotEmpty()) text(context.getString(R.string.timing_review_source,
            finding.sources.joinToString("\n") { result.snapshot.location(context, it) }))
        if (finding.target.calls.isNotEmpty()) text(context.getString(R.string.timing_review_called,
            finding.target.calls.joinToString("\n") { result.snapshot.location(context, TimingPlace(it.sceneId, it.ruleId, it.actionId, it.branch)) }))
        if (finding.durationMs > 0) text(context.getString(R.string.timing_review_duration, finding.durationMs))
        if (finding.insert != TimingInsert.NONE) {
            text(if (finding.insert == TimingInsert.AFTER_SOURCE) context.getString(R.string.timing_review_multiple, finding.sources.size)
                else context.getString(R.string.timing_review_before))
            button(R.string.timing_review_pause) { configure(ActionTypeChoice.Pause) }
            button(R.string.timing_review_condition) { configure(ActionTypeChoice.WaitCondition) }
        }
        if (finding.requiresReview && finding.level != TimingLevel.CONFIGURATION && finding.reason != TimingReason.STALE_POSITION && finding.key !in result.ignored)
            button(R.string.timing_review_continuous) {
                busy = true
                lifecycleScope.launch {
                    val edit = edition.timingWorkspace.keepContinuous(result.report.revision, finding.key)
                    busy = false
                    showResult(edit)
                    if (edit == TimingWorkspace.EditResult.APPLIED) back()
                }
            }
        if (finding.key in result.ignored) button(R.string.timing_review_restore) {
            busy = true
            lifecycleScope.launch {
                val edit = edition.timingWorkspace.reviewAgain(result.report.revision, finding.key)
                busy = false
                if (edit == TimingWorkspace.EditResult.APPLIED) back() else showResult(edit)
            }
        }
        button(if (finding.target.calls.isEmpty()) R.string.timing_review_locate else R.string.timing_review_locate_call) {
            backAndThen { locate(finding.target.rootPlace()) }
        }
        return binding.root
    }
    override fun onDialogCreated(dialog: BottomSheetDialog) = Unit
    override fun onResume() {
        super.onResume()
        busy = false
        if (releaseEditorOnResume) { releaseEditorOnResume = false; edition.endTimingEdit() }
        waitingForApply?.let { guard ->
            waitingForApply = null
            busy = true
            lifecycleScope.launch {
                val edit = edition.timingWorkspace.apply(result.report.revision, finding.key, guard)
                busy = false
                showResult(edit)
                if (edit == TimingWorkspace.EditResult.APPLIED) back()
            }
        }
    }
    override fun onDestroy() {
        if (!isRecreatingView && releaseEditorOnResume) { releaseEditorOnResume = false; edition.endTimingEdit() }
        super.onDestroy()
    }
    private fun text(value: String) {
        binding.timingDetails.addView(MaterialTextView(context).apply { text = value
            setTextAppearance(R.style.AppTheme_Type_BodyMedium)
            setPadding(0, 0, 0, (16 * resources.displayMetrics.density).toInt()) }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun button(title: Int, clicked: () -> Unit) {
        binding.timingDetails.addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(title); minHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener { debounceUserInteraction { if (!busy) clicked() } }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun configure(choice: ActionTypeChoice) {
        val place = if (finding.insert == TimingInsert.AFTER_SOURCE) finding.sources.firstOrNull() else finding.target
        val scene = place?.let { result.snapshot.scenes[it.sceneId] }
        val rule = scene?.rules?.firstOrNull { it.id == place.ruleId }
        if (scene == null || rule == null || !edition.beginTimingEdit(scene, rule)) { showResult(TimingWorkspace.EditResult.STALE); return }
        val action = when (choice) {
            ActionTypeChoice.Pause -> Pause(edition.editedItemsBuilder.newActionIdentifier(), rule.id, context.getString(R.string.item_pause_title), priority = 0, pauseDuration = 500)
            else -> WaitCondition(edition.editedItemsBuilder.newActionIdentifier(), rule.id, context.getString(R.string.unified_wait_title),
                conditionSet = finding.suggestedConditions?.forEvent(rule.id) ?: com.xm.zidonghua.core.domain.model.condition.ConditionSet())
        }
        val configurator = object : ActionConfigurator {
            override fun getActionTypeChoices() = listOf(ActionTypeChoice.Pause, ActionTypeChoice.WaitCondition)
            override fun createAction(context: Context, choice: ActionTypeChoice) = action
            override fun startActionEdition(action: Action) { edition.startActionEdition(action) }
            override fun upsertEditedAction() {
                waitingForApply = edition.editionState.getEditedAction<Action>()
                releaseEditorOnResume = true
            }
            override fun removeEditedAction() { releaseEditorOnResume = true }
            override fun dismissEditedAction() { releaseEditorOnResume = true }
        }
        busy = true
        showActionConfigDialog(configurator, action)
    }
}
private fun OverlayDialog.showResult(result: TimingWorkspace.EditResult, undone: Boolean = false) {
    Toast.makeText(context, when (result) {
        TimingWorkspace.EditResult.APPLIED -> if (undone) R.string.timing_review_undone else R.string.timing_review_applied
        TimingWorkspace.EditResult.STALE -> R.string.timing_review_stale
        TimingWorkspace.EditResult.INVALID -> R.string.timing_review_invalid
    }, Toast.LENGTH_LONG).show()
}
