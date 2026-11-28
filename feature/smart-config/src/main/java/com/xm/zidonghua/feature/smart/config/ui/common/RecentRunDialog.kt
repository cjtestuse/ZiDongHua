package com.xm.zidonghua.feature.smart.config.ui.common

import com.xm.zidonghua.core.ui.utils.formatDuration
import android.content.Context
import android.os.SystemClock
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView
import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.domain.RecentRun
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogRecentRunBinding
import java.text.DateFormat
import java.util.Date

/** Explicit, short-lived navigation only; it never starts execution or persists an editor draft. */
object RunResultNavigation {
    data class Target(val sceneId: Long, val ruleId: Long, val actionId: Long?, val requestedAt: Long = SystemClock.elapsedRealtime())
    @Volatile private var target: Target? = null
    fun request(sceneId: Long, ruleId: Long, actionId: Long?) { target = Target(sceneId,ruleId,actionId) }
    fun take(sceneId: Long): Target? {
        val request = target ?: return null
        if (SystemClock.elapsedRealtime() - request.requestedAt > 300_000) { target = null; return null }
        if (request.sceneId != sceneId) { target = null; return null }
        target = null; return request
    }
}

internal fun runReason(context: Context, reason: DiagnosticReason, completed: Boolean = false): String = context.getString(when(reason) {
    DiagnosticReason.NONE -> R.string.productivity_run_processed
    DiagnosticReason.ALL_RULES_COMPLETE -> R.string.productivity_run_finished
    DiagnosticReason.USER_OR_CALLER_CANCELLED -> if (completed) R.string.productivity_run_stopped else R.string.productivity_run_interrupted
    DiagnosticReason.CONDITIONS_UNMET -> if(completed) R.string.productivity_run_else else R.string.productivity_run_unmet
    DiagnosticReason.TIMER_NOT_DUE, DiagnosticReason.TIMER_NOT_ARMED, DiagnosticReason.BROADCAST_NOT_RECEIVED -> R.string.productivity_run_unmet
    DiagnosticReason.DISABLED -> R.string.productivity_run_disabled
    DiagnosticReason.COOLDOWN -> R.string.productivity_run_cooldown
    DiagnosticReason.LIMIT_REACHED -> R.string.productivity_run_limited
    DiagnosticReason.DURATION_LIMIT -> R.string.productivity_run_time_limit
    DiagnosticReason.TIMEOUT -> if(completed) R.string.productivity_run_timeout_continue else R.string.unified_execution_timeout
    DiagnosticReason.INPUT_TIMEOUT -> R.string.unified_execution_input_timeout
    DiagnosticReason.TARGET_NOT_OBSERVED -> R.string.unified_execution_launch_unconfirmed
    DiagnosticReason.NAVIGATION_NOT_SETTLED -> R.string.unified_execution_navigation_unsettled
    DiagnosticReason.UI_NOT_READY -> R.string.unified_execution_ui_not_ready
    DiagnosticReason.DISPLAY_CHANGED -> R.string.unified_execution_display_changed
    DiagnosticReason.FRAME_UNAVAILABLE, DiagnosticReason.PROJECTION_LOST -> R.string.unified_execution_frame
    DiagnosticReason.MISSING_RESOURCE, DiagnosticReason.REFERENCE_IMAGE_MISSING, DiagnosticReason.DETECTOR_UNAVAILABLE -> R.string.unified_execution_resource
    DiagnosticReason.SERVICE_UNAVAILABLE, DiagnosticReason.SERVICE_DISCONNECTED, DiagnosticReason.PERMISSION_DENIED -> R.string.productivity_run_permission
    DiagnosticReason.NO_CLICK_POSITION -> R.string.productivity_run_no_position
    DiagnosticReason.INVALID_CONFIGURATION, DiagnosticReason.COUNTER_MISSING -> R.string.productivity_run_invalid
    else -> R.string.unified_execution_failed
})

internal fun runEndingReason(context: Context, reason: DiagnosticReason): String =
    if (reason == DiagnosticReason.USER_OR_CALLER_CANCELLED) context.getString(R.string.productivity_run_stopped)
    else runReason(context, reason, completed = false)

/** Resolve by stable ID, including an action inside a conditional branch. */
internal fun RuleEvent.rootActionFor(actionId: Long): Action? = actions.firstOrNull { action ->
    action.getValidId() == actionId || (action is ConditionalActionGroup &&
        (action.thenActions + action.elseActions).any { it.containsAction(actionId) })
}
private fun Action.containsAction(id: Long): Boolean = getValidId() == id || this is ConditionalActionGroup &&
    (thenActions + elseActions).any { it.containsAction(id) }

fun Context.showRecentRunResult(run: RecentRun?, rules: List<RuleEvent>, overlay: Boolean = false,
    onClear: () -> Unit, onEdit: (ruleId: Long, actionId: Long?) -> Unit) {
    val builder = MaterialAlertDialogBuilder(this)
    if (run == null) {
        val dialog = builder.setTitle(R.string.productivity_run_title).setMessage(R.string.productivity_run_empty)
            .setNegativeButton(android.R.string.ok, null).create()
        if(overlay) dialog.showAsOverlay() else dialog.show()
        return
    }
    val dialogContext = builder.context
    val binding = DialogRecentRunBinding.inflate(android.view.LayoutInflater.from(dialogContext))
    androidx.core.view.ViewCompat.setAccessibilityHeading(binding.recentRunTitle, true)
    val density = resources.displayMetrics.density
    fun dp(n:Int)=(n*density).toInt()
    val content = binding.recentRunEntries
    fun text(value:String) = MaterialTextView(dialogContext).apply {
        setTextAppearance(com.xm.zidonghua.core.ui.R.style.AppTheme_Type_BodyMedium)
        setPadding(0,dp(8),0,dp(8)); this.text=value
    }
    content.addView(text(getString(R.string.productivity_run_summary,
        runEndingReason(this,run.reason), DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(run.endedAt)),
        run.ruleExecutions, formatDuration((run.endedAt-run.startedAt).coerceAtLeast(0)))))
    content.addView(text(getString(R.string.recent_run_rounds, run.completedSceneRounds)))
    content.addView(text(getString(R.string.productivity_run_footer)))
    // Latest issues first; retain chronological order within each class and avoid repeated identical rows.
    val rows=run.entries.distinctBy { listOf(it.ruleId,it.actionId,it.reason,it.completed) }
        .sortedBy { if(it.reason != DiagnosticReason.NONE && !it.completed) 0 else if(it.reason != DiagnosticReason.NONE) 1 else 2 }
    val dialog = builder.setView(binding.root).create()
    dialog.window?.setTitle(getString(R.string.productivity_run_title))
    binding.recentRunClose.setOnClickListener { dialog.dismiss() }
    binding.recentRunClear.setOnClickListener { onClear(); dialog.dismiss() }
    rows.forEach { entry ->
        val rule=rules.firstOrNull { it.getValidId()==entry.ruleId }
        val action=rule?.allActions()?.firstOrNull { it.getValidId()==entry.actionId }
        val label=rule?.let { getString(R.string.productivity_run_rule, rules.indexOf(it)+1,it.name) } ?: getString(R.string.productivity_run_removed)
        val details=action?.let { getString(R.string.productivity_run_action,it.priority+1,it.name.orEmpty()) }
        val button=(android.view.LayoutInflater.from(dialogContext).inflate(R.layout.item_run_result,content,false) as MaterialButton).apply {
            text=listOfNotNull(label,details,runReason(this@showRecentRunResult,entry.reason,entry.completed)).joinToString("\n")
            gravity=android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            isAllCaps=false; textAlignment=android.view.View.TEXT_ALIGNMENT_VIEW_START
            setTextAppearance(com.xm.zidonghua.core.ui.R.style.AppTheme_Type_BodyMedium)
            minHeight=dp(64); setPadding(dp(12),dp(8),dp(12),dp(8))
            setIconResource(R.drawable.ic_chevron_right); iconGravity=MaterialButton.ICON_GRAVITY_END
            setOnClickListener {
                if(rule==null || entry.actionId!=null && action==null) Toast.makeText(context,R.string.productivity_run_missing,Toast.LENGTH_LONG).show()
                else { dialog.dismiss(); onEdit(entry.ruleId,entry.actionId) }
            }
        }
        content.addView(button,LinearLayout.LayoutParams(-1,-2))
    }
    if(overlay) dialog.showAsOverlay() else dialog.show()
}
