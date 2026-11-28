package com.xm.zidonghua.feature.smart.config.ui.condition

import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.common.overlays.dialog.implementation.DialogChoice
import com.xm.zidonghua.core.common.overlays.dialog.implementation.MultiChoiceDialog
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.common.starters.withScreenCapture
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.ScreenConditionCreatorViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.color.ColorConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.color.capture.ColorCaptureMenu
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.image.CaptureMenu
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.image.ImageConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.number.NumberConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.TextConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.selection.*
import com.xm.zidonghua.feature.smart.config.ui.condition.RuleConditionsViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.selection.*
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.broadcast.BroadcastReceivedConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.counter.CounterReachedConditionDialog
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer.TimerReachedConditionDialog

/** Shared editor flow: the rule overview and management list use the same save/cancel semantics. */
internal fun BaseOverlay.editRuleCondition(condition: Condition, viewModel: RuleConditionsViewModel, purpose: ConditionPurpose = ConditionPurpose.START) {
    viewModel.startConditionEdition(condition)
    val listener = object : OnConditionConfigCompleteListener {
        override fun onConfirmClicked() { viewModel.upsertEditedCondition() }
        override fun onDeleteClicked() { viewModel.removeEditedCondition() }
        override fun onDismissClicked() { viewModel.dismissEditedCondition() }
    }
    val editor = when (condition) {
        is ScreenCondition.Image -> ImageConditionDialog(listener, purpose)
        is ScreenCondition.Color -> ColorConditionDialog(listener, purpose)
        is ScreenCondition.Number -> NumberConditionDialog(listener, purpose)
        is ScreenCondition.Text -> TextConditionDialog(listener, purpose)
        is TriggerCondition.OnBroadcastReceived -> BroadcastReceivedConditionDialog(listener, purpose)
        is TriggerCondition.OnCounterCountReached -> CounterReachedConditionDialog(listener, purpose)
        is TriggerCondition.OnTimerReached -> TimerReachedConditionDialog(listener, purpose)
    }
    overlayManager.navigateTo(context, editor, hideCurrent = true)
}

internal fun BaseOverlay.showRuleConditionPicker(viewModel: RuleConditionsViewModel, screenCreator: ScreenConditionCreatorViewModel,
    pending: (Boolean) -> Unit = {}, onCancelled: () -> Unit = {}, purpose: ConditionPurpose = ConditionPurpose.START) {
    overlayManager.navigateTo(context, MultiChoiceDialog<DialogChoice>(
        R.style.ScenarioConfigTheme, purpose.title,
        allScreenConditionChoices() + allTriggerConditionChoices(), { choice ->
            pending(true)
            withScreenCapture(required = choice is ScreenConditionTypeChoice, onCancelled = { pending(false); onCancelled() }) {
                when (choice) {
                    ScreenConditionTypeChoice.OnImageDetected -> { pending(false); overlayManager.navigateTo(context,
                        CaptureMenu { pending(false); editRuleCondition(it, viewModel, purpose) }, hideCurrent = true) }
                    ScreenConditionTypeChoice.OnColorDetected -> { pending(false); overlayManager.navigateTo(context,
                        ColorCaptureMenu { position, color -> pending(true); screenCreator.createColorCondition(context, position, color) { pending(false); editRuleCondition(it, viewModel, purpose) } }, hideCurrent = true) }
                    ScreenConditionTypeChoice.OnNumberDetected -> screenCreator.createNumberCondition(context) { pending(false); editRuleCondition(it, viewModel, purpose) }
                    ScreenConditionTypeChoice.OnTextDetected -> screenCreator.createTextCondition(context) { pending(false); editRuleCondition(it, viewModel, purpose) }
                    is TriggerConditionTypeChoice -> { pending(false); editRuleCondition(viewModel.createNewTriggerCondition(context, choice), viewModel, purpose) }
                }
            }
        }, onCanceled = { pending(false); onCancelled() }))
}
