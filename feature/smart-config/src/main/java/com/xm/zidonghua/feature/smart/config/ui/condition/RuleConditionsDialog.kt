package com.xm.zidonghua.feature.smart.config.ui.condition

import com.xm.zidonghua.core.ui.bindings.dialogs.setBackNavigation

import com.xm.zidonghua.feature.smart.config.ui.common.starters.withScreenCapture
import com.xm.zidonghua.core.ui.bindings.buttons.QuickAction
import com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonVisibility
import com.xm.zidonghua.core.ui.bindings.lists.setEmptyText
import com.xm.zidonghua.core.ui.bindings.lists.updateState
import com.xm.zidonghua.core.ui.menus.OverflowMenuAction
import com.xm.zidonghua.core.ui.menus.showOverflowMenu
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogTriggerConditionsBinding
import com.xm.zidonghua.feature.smart.config.databinding.ItemRuleConditionBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.*
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.ScreenConditionCreatorViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.selection.*
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.selection.*
import com.xm.zidonghua.feature.smart.config.ui.copy.condition.ConditionCopyDialog
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.conditiontry.TryImageConditionOverlayMenu
import com.xm.zidonghua.feature.smart.config.ui.debug.debugExplanation
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import kotlinx.coroutines.launch

/** One condition list and one chooser for every rule condition source. */
class RuleConditionsDialog(private val purpose: ConditionPurpose = ConditionPurpose.START, private val onClosed: (() -> Unit)? = null) : OverlayDialog(R.style.ScenarioConfigTheme) {
    private val viewModel: com.xm.zidonghua.feature.smart.config.ui.condition.RuleConditionsViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java, creator = { triggerConditionsViewModel() })
    private val screenCreator: ScreenConditionCreatorViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java, creator = { screenConditionCreatorViewModel() })
    private val returnPosition = com.xm.zidonghua.feature.smart.config.ui.common.ListReturnPosition()
    override fun onPause() { returnPosition.save(binding.layoutLoadableList.list); super.onPause() }
    private lateinit var binding: DialogTriggerConditionsBinding
    private val conditionsAdapter = RuleConditionsAdapter(::editCondition, ::showConditionMenu) { condition, loaded -> viewModel.getConditionBitmap(condition, loaded) }

    override fun onDestroy() { if (!isRecreatingView) onClosed?.invoke(); super.onDestroy() }

    override fun onCreateView(): ViewGroup {
        binding = DialogTriggerConditionsBinding.inflate(LayoutInflater.from(context)).apply {
            layoutTopBar.dialogTitle.setText(purpose.title)
            layoutTopBar.setButtonVisibility(DialogNavigationButton.SAVE, View.GONE)
            layoutTopBar.setButtonVisibility(DialogNavigationButton.DELETE, View.GONE)
            layoutTopBar.setButtonVisibility(DialogNavigationButton.DISMISS, View.VISIBLE)
            layoutTopBar.setBackNavigation()
            layoutTopBar.buttonDismiss.setDebouncedOnClickListener { back() }
            EditorListActions(layoutTopBar, creationButtons).apply { show(
                create = QuickAction(R.string.create_condition) { debounceUserInteraction { showConditionChoices() } },
                copy = QuickAction(R.string.copy_condition) { debounceUserInteraction { showConditionCopyDialog() } },
                save = QuickAction(R.string.config_finish) { debounceUserInteraction { back() } },
            ); reserveListSpace(layoutLoadableList.list) }
            layoutLoadableList.setEmptyText(purpose.emptyTitle, purpose.emptyDescription)
            layoutLoadableList.list.apply {
                layoutManager = LinearLayoutManager(context)
                adapter = conditionsAdapter
            }
        }
        return binding.root
    }

    private fun showConditionCopyDialog() {
        overlayManager.navigateTo(context, ConditionCopyDialog(false, { selected ->
                    selected.forEach { condition ->
                        viewModel.startConditionEdition(condition)
                        viewModel.upsertEditedCondition()
                        viewModel.dismissEditedCondition()
                    }
                }, requestAllConditions = true))
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.configuredConditions.collect { conditions ->
                    binding.layoutLoadableList.updateState(conditions)
                    conditionsAdapter.submitList(conditions) { returnPosition.submitted(binding.layoutLoadableList.list, conditions.map { it.condition.id }) }
                }
            }
        }
    }

    private fun showConditionChoices() { showRuleConditionPicker(viewModel, screenCreator, purpose = purpose) }

    private fun editCondition(condition: Condition) { returnPosition.edit(condition.id); editRuleCondition(condition, viewModel, purpose) }

    private fun showConditionMenu(condition: Condition, anchor: View) {
        val index = conditionsAdapter.currentList.indexOfFirst { it.condition.id == condition.id }
        if (index < 0) return
        anchor.showOverflowMenu(buildList {
            add(OverflowMenuAction(R.string.rule_move_up, enabled = index > 0) { viewModel.moveCondition(condition, -1) })
            add(OverflowMenuAction(R.string.rule_move_down, enabled = index < conditionsAdapter.itemCount - 1) { viewModel.moveCondition(condition, 1) })
            if (condition is ScreenCondition) add(OverflowMenuAction(R.string.rule_test_condition) {
                withScreenCapture { screenCreator.getEditedScenario()?.let { scenario ->
                    overlayManager.navigateTo(context, TryImageConditionOverlayMenu(scenario, condition,
                        explainResult = { it.debugExplanation(context) },
                        onNewThresholdSelected = { viewModel.updateThreshold(condition, it) }), hideCurrent = true)
                } }
            })
            add(OverflowMenuAction(R.string.rule_delete_condition, destructive = true) { confirmDelete(condition) })
        })
    }

    private fun confirmDelete(condition: Condition) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.rule_delete_condition_title)
            .setMessage(buildString {
                append(context.getString(R.string.rule_delete_condition_message, condition.name))
                if (viewModel.isConditionRelatedToClick(condition)) {
                    append("\n\n").append(context.getString(R.string.warning_dialog_message_condition_delete_associated_action))
                }
            })
            .setPositiveButton(R.string.rule_delete_condition) { _, _ -> viewModel.removeCondition(condition) }
            .setNegativeButton(android.R.string.cancel, null)
            .create().showAsOverlay()
    }
}

private class RuleConditionsAdapter(
    private val edit: (Condition) -> Unit,
    private val menu: (Condition, View) -> Unit,
    private val bitmapProvider: (ScreenCondition.Image, (android.graphics.Bitmap?) -> Unit) -> kotlinx.coroutines.Job,
) : ListAdapter<UiCondition, RuleConditionsAdapter.Holder>(object : DiffUtil.ItemCallback<UiCondition>() {
    override fun areItemsTheSame(a: UiCondition, b: UiCondition) = a.condition.id == b.condition.id
    override fun areContentsTheSame(a: UiCondition, b: UiCondition) = a == b
}) {
    class Holder(val binding: ItemRuleConditionBinding) : RecyclerView.ViewHolder(binding.root) {
        var loading: kotlinx.coroutines.Job? = null
        var boundId: com.xm.zidonghua.core.base.identifier.Identifier? = null
    }
    override fun onViewRecycled(holder: Holder) { holder.loading?.cancel(); holder.boundId = null }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemRuleConditionBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        holder.loading?.cancel()
        holder.boundId = item.condition.id
        holder.binding.apply {
            conditionName.text = item.name
            conditionDetails.text = when (item) {
                is UiTriggerCondition -> item.description
                is UiScreenCondition -> root.context.getString(item.shouldBeVisibleTextRes) + " · " + item.thresholdText
            }
            conditionTypeIcon.setImageResource(item.iconRes)
            if (item.condition is ScreenCondition.Image) holder.loading = bitmapProvider(item.condition as ScreenCondition.Image) { image ->
                if (holder.boundId == item.condition.id && image != null) conditionTypeIcon.setImageBitmap(image)
            }
            buttonMore.setOnClickListener { menu(item.condition, it) }
            root.setOnClickListener { edit(item.condition) }
            root.setOnLongClickListener { menu(item.condition, buttonMore); true }
        }
    }
}
