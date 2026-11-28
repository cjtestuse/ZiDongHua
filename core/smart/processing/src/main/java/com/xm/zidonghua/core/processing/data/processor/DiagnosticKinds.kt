package com.xm.zidonghua.core.processing.data.processor

import com.xm.zidonghua.core.base.diagnostics.DiagnosticKind
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*

internal fun Action.diagnosticKind(): DiagnosticKind = when (this) {
    is Click -> DiagnosticKind.CLICK; is Swipe -> DiagnosticKind.SWIPE; is Pause -> DiagnosticKind.PAUSE
    is Intent -> if (isBroadcast) DiagnosticKind.BROADCAST else DiagnosticKind.APP_CALL
    is ToggleEvent -> DiagnosticKind.TOGGLE_RULE; is ChangeCounter -> DiagnosticKind.CHANGE_COUNTER
    is Notification -> DiagnosticKind.NOTIFICATION; is SystemAction -> DiagnosticKind.SYSTEM_ACTION
    is Touch -> DiagnosticKind.TOUCH; is WaitCondition -> DiagnosticKind.WAIT_CONDITION
    is ConditionalActionGroup -> DiagnosticKind.CONDITIONAL_GROUP
    is SetText -> DiagnosticKind.SET_TEXT; is RunScene -> DiagnosticKind.RUN_SCENE
}

internal fun Condition.diagnosticKind(): DiagnosticKind = when (this) {
    is ScreenCondition.Image -> DiagnosticKind.IMAGE; is ScreenCondition.Color -> DiagnosticKind.COLOR
    is ScreenCondition.Text -> DiagnosticKind.TEXT; is ScreenCondition.Number -> DiagnosticKind.NUMBER
    is TriggerCondition.OnCounterCountReached -> DiagnosticKind.COUNTER
    is TriggerCondition.OnTimerReached -> if (isScheduled) DiagnosticKind.CRON else DiagnosticKind.TIMER
    is TriggerCondition.OnBroadcastReceived -> DiagnosticKind.BROADCAST_CONDITION
}
