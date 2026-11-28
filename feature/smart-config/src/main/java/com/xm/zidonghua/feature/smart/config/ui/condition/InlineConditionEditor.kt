package com.xm.zidonghua.feature.smart.config.ui.condition

import android.view.LayoutInflater
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.feature.smart.config.databinding.IncludeConditionSetCardBinding
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.ScreenConditionCreatorViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** Owns precisely one nested draft, including picker/capture cancellation and nested action editors. */
internal class InlineConditionEditor(private val owner: OverlayDialog, private val edition: EditionRepository) {
    private val model: RuleConditionsViewModel by owner.viewModels(ScenarioConfigViewModelsEntryPoint::class.java, { triggerConditionsViewModel() })
    private val creator: ScreenConditionCreatorViewModel by owner.viewModels(ScenarioConfigViewModelsEntryPoint::class.java, { screenConditionCreatorViewModel() })
    private var depth: Int? = null
    private var pending = false
    private var completed: ((ConditionSet) -> Unit)? = null
    private var lastInteraction = 0L
    private fun interact(block: () -> Unit) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (depth != null || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || now - lastInteraction < 400) return
        lastInteraction = now; block()
    }
    fun card(set: ConditionSet, purpose: ConditionPurpose, changed: (ConditionSet) -> Unit): android.view.View {
        val binding = IncludeConditionSetCardBinding.inflate(LayoutInflater.from(owner.context))
        fun begin() {
            check(depth == null)
            val event = requireNotNull(edition.editionState.getEditedEvent())
            edition.pushInlineEditor(event.copy(conditions = set.conditions, conditionOperator = set.operator, actions = emptyList()))
            depth = edition.inlineEditorDepth; completed = changed
        }
        val card = ConditionSetCard(binding,
            add = { interact { begin(); pending = true
                owner.showRuleConditionPicker(model, creator, { pending = it }, ::finish, purpose) } },
            edit = { index -> interact { set.conditions.getOrNull(index)?.let { begin(); owner.editRuleCondition(it, model, purpose) } } },
            manage = { interact { begin(); owner.overlayManager.navigateTo(owner.context, RuleConditionsDialog(purpose), hideCurrent = true) } },
            operatorChanged = { changed(set.copy(operator = it)) }, purpose = purpose)
        card.render(set.conditions.map { it.toConfigurationItem(owner.context) }, set.operator)
        return binding.root
    }
    fun resume(render: () -> Unit) {
        owner.lifecycleScope.launch {
            yield()
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !pending) {
                finish(); render()
            }
        }
    }
    private fun finish() {
        val expected = depth ?: return
        if (edition.inlineEditorDepth != expected) return
        val result = edition.popInlineEditor(); depth = null
        completed?.invoke(ConditionSet(result.conditions, result.conditionOperator)); completed = null
    }
}
