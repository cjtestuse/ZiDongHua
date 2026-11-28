package com.xm.zidonghua.scenarios.export

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.divider.MaterialDivider
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.textview.MaterialTextView
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.settings.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Group and scene rows stay on one page; selection is a draft retained through rotation. */
@AndroidEntryPoint
class GroupedExportDialog : DialogFragment() {
    private val viewModel: SettingsViewModel by viewModels()
    private var selection: GroupedExportSelection? = null
    private var restored = emptySet<Long>()
    private lateinit var all: MaterialCheckBox
    private lateinit var count: MaterialTextView
    private lateinit var status: MaterialTextView
    private lateinit var progress: CircularProgressIndicator
    private lateinit var list: RecyclerView
    private var loading: Job? = null
    private var loadFailed = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        restored = savedInstanceState?.getLongArray(SELECTION)?.toSet() ?: selection?.selectedIds?.toSet().orEmpty()
        val builder = MaterialAlertDialogBuilder(requireContext())
        val context = builder.context
        val body = ExportSelectionContent(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(16), 0) }
        val header = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        all = MaterialCheckBox(context).apply {
            setText(R.string.menu_item_title_select_all); minHeight = dp(48)
            setTextAppearance(R.style.AppTheme_Type_BodyMedium)
            setOnClickListener { selection?.toggleAll(); render() }
        }
        count = MaterialTextView(context).apply {
            setTextAppearance(R.style.AppTheme_Type_BodySmall)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
        }
        header.addView(all, LinearLayout.LayoutParams(0, -2, 1f)); header.addView(count, LinearLayout.LayoutParams(-2, -2))
        body.addView(header)
        body.addView(MaterialDivider(context), LinearLayout.LayoutParams(-1, dp(1)))
        progress = CircularProgressIndicator(context).apply { isIndeterminate = true; indicatorSize = dp(28); trackThickness = dp(3) }
        body.addView(progress, LinearLayout.LayoutParams(dp(32), dp(32)).apply { gravity = android.view.Gravity.CENTER; setMargins(0, dp(16), 0, dp(16)) })
        status = MaterialTextView(context).apply {
            setTextAppearance(R.style.AppTheme_Type_BodyMedium); gravity = android.view.Gravity.CENTER
            setPadding(dp(8), dp(16), dp(8), dp(16)); visibility = View.GONE
        }
        body.addView(status)
        list = (LayoutInflater.from(context).inflate(R.layout.grouped_export_list, body, false) as ExportSceneList).apply {
            layoutManager = LinearLayoutManager(context); itemAnimator = null
        }
        body.addView(list, LinearLayout.LayoutParams(-1, -2))
        body.addView(MaterialTextView(context).apply {
            setText(R.string.export_dependency_hint); setTextAppearance(R.style.AppTheme_Type_BodySmall)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(dp(8), dp(8), dp(8), dp(4))
        })
        val dialog = builder.setTitle(R.string.scenario_export_select).setView(body)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.export_retry, null)
            .setPositiveButton(R.string.product_export) { _, _ ->
                selection?.selectedIds?.takeIf { it.isNotEmpty() }?.let {
                    parentFragmentManager.setFragmentResult(RESULT, Bundle().apply { putLongArray(IDS, it.toLongArray()) })
                }
            }.create()
        load()
        return dialog
    }
    override fun onStart() {
        super.onStart()
        (dialog as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).apply {
            visibility = if (loadFailed) View.VISIBLE else View.GONE; setOnClickListener { load() }
        }
        render()
    }
    private fun load() {
        loading?.cancel()
        loadFailed = false
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_NEUTRAL)?.visibility = View.GONE
        progress.visibility = View.VISIBLE; status.visibility = View.GONE; list.visibility = View.GONE
        selection = null; render()
        loading = lifecycleScope.launch {
            try {
                val scenes = viewModel.getBackupCandidates().map { ExportScene(it.scenarioId, it.displayName,
                    it.groupName?.takeIf(String::isNotBlank) ?: getString(R.string.default_group_name)) }
                selection = GroupedExportSelection(scenes, restored)
                list.adapter = ExportSelectionAdapter(checkNotNull(selection), ::render)
                progress.visibility = View.GONE; list.visibility = View.VISIBLE
                if (scenes.isEmpty()) { status.setText(R.string.export_no_scenes); status.visibility = View.VISIBLE }
                render()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                loadFailed = true
                DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = failure)
                progress.visibility = View.GONE; status.setText(R.string.export_load_failed); status.visibility = View.VISIBLE
                (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_NEUTRAL)?.visibility = View.VISIBLE
            }
        }
    }
    private fun render() {
        val model = selection
        all.isEnabled = model?.totalCount?.let { it > 0 } == true
        all.checkedState = (model?.state ?: ExportCheckState.NONE).materialState
        count.text = getString(R.string.export_selected_count, model?.selectedCount ?: 0, model?.totalCount ?: 0)
        (list.adapter as? ExportSelectionAdapter)?.refresh()
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            isEnabled = model?.selectedCount?.let { it > 0 } == true
            text = if (model?.selectedCount?.let { it > 0 } == true) getString(R.string.export_action_count, model.selectedCount)
                else getString(R.string.product_export)
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLongArray(SELECTION, selection?.selectedIds?.toLongArray() ?: restored.toLongArray())
        super.onSaveInstanceState(outState)
    }
    override fun onDestroyView() { loading?.cancel(); super.onDestroyView() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    companion object {
        const val TAG = "grouped_scene_export"
        const val RESULT = "grouped_scene_export_selected"
        const val IDS = "scene_ids"
        private const val SELECTION = "selected_scene_ids"
    }
}

/** Allocate the list from the dialog's actual remaining height, including its fixed footer. */
internal class ExportSelectionContent(context: Context) : LinearLayout(context) {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val list = (0 until childCount).map { getChildAt(it) }.filterIsInstance<ExportSceneList>().firstOrNull()
        if (list != null) {
            var fixed = paddingTop + paddingBottom
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (child === list || child.visibility == View.GONE) continue
                val params = child.layoutParams as LayoutParams
                val childWidth = ViewGroup.getChildMeasureSpec(widthSpec,
                    paddingLeft + paddingRight + params.leftMargin + params.rightMargin, params.width)
                val childHeight = if (params.height >= 0) View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY)
                    else View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                child.measure(childWidth, childHeight)
                fixed += child.measuredHeight + params.topMargin + params.bottomMargin
            }
            val screen = (resources.configuration.screenHeightDp * resources.displayMetrics.density).toInt()
            val available = if (View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.UNSPECIFIED) screen else View.MeasureSpec.getSize(heightSpec)
            list.heightLimit = minOf(screen / 2, (available - fixed).coerceAtLeast(0))
        }
        super.onMeasure(widthSpec, heightSpec)
    }
}

internal class ExportSceneList @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : RecyclerView(context, attrs) {
    var heightLimit = Int.MAX_VALUE
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val available = if (View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.UNSPECIFIED) heightLimit
            else minOf(heightLimit, View.MeasureSpec.getSize(heightSpec))
        super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST))
    }
}

internal class ExportSelectionAdapter(private val model: GroupedExportSelection, private val changed: () -> Unit) : RecyclerView.Adapter<ExportSelectionAdapter.Holder>() {
    private data class Row(val group: ExportGroup, val scene: ExportScene?)
    private val rows = model.groups.flatMap { group -> listOf(Row(group, null)) + group.scenes.map { Row(group, it) } }
    class Holder(val check: MaterialCheckBox) : RecyclerView.ViewHolder(check)
    override fun getItemCount() = rows.size
    override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(MaterialCheckBox(parent.context).apply {
        layoutParams = RecyclerView.LayoutParams(-1, -2); minHeight = (48 * resources.displayMetrics.density).toInt()
        maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
    })
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.check.apply {
            setPadding(0, 0, 0, 0)
            val indent = if (row.scene == null) 0 else (24 * resources.displayMetrics.density).toInt()
            val params = layoutParams as RecyclerView.LayoutParams
            if (params.marginStart != indent) { params.marginStart = indent; layoutParams = params }
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, row.scene == null)
            setTextAppearance(if (row.scene == null) R.style.AppTheme_Type_TitleSmall else R.style.AppTheme_Type_BodyMedium)
            text = row.scene?.name ?: context.getString(R.string.export_group_count, row.group.name, row.group.scenes.size)
            checkedState = if (row.scene == null) model.state(row.group).materialState
                else if (model.isSelected(row.scene.id)) MaterialCheckBox.STATE_CHECKED else MaterialCheckBox.STATE_UNCHECKED
            contentDescription = if (row.scene == null) context.getString(R.string.export_group_selected,
                row.group.name, model.selectedCount(row.group), row.group.scenes.size) else row.scene.name
            setOnClickListener {
                if (row.scene == null) model.toggleGroup(row.group) else model.toggleScene(row.scene.id)
                changed()
            }
        }
    }
    fun refresh() { if (itemCount > 0) notifyItemRangeChanged(0, itemCount, Unit) }
}
private val ExportCheckState.materialState: Int get() = when (this) {
    ExportCheckState.NONE -> MaterialCheckBox.STATE_UNCHECKED
    ExportCheckState.SOME -> MaterialCheckBox.STATE_INDETERMINATE
    ExportCheckState.ALL -> MaterialCheckBox.STATE_CHECKED
}
