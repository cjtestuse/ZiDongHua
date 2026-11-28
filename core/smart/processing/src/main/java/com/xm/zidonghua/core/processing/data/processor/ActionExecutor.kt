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
package com.xm.zidonghua.core.processing.data.processor

import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.common.actions.ActivityLaunchFailure
import com.xm.zidonghua.core.common.actions.ActivityLaunchException
import com.xm.zidonghua.core.common.actions.ActivityLaunchStatus
import com.xm.zidonghua.core.common.actions.ActivityLaunchRequest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Point
import android.util.Log

import com.xm.zidonghua.core.base.workarounds.UnblockGestureScheduler
import com.xm.zidonghua.core.base.workarounds.buildUnblockGesture
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.common.actions.gesture.buildSingleStroke
import com.xm.zidonghua.core.common.actions.gesture.line
import com.xm.zidonghua.core.common.actions.gesture.moveTo
import com.xm.zidonghua.core.common.actions.model.ActionNotificationRequest
import com.xm.zidonghua.core.common.actions.text.findCounterReferences
import com.xm.zidonghua.core.common.actions.text.replaceCounterReferences
import com.xm.zidonghua.core.common.actions.utils.getPauseDurationMs
import com.xm.zidonghua.core.domain.model.counter.CounterOperationValue
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.Intent
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.action.Swipe
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.action.ChangeCounter
import com.xm.zidonghua.core.domain.model.action.Notification
import com.xm.zidonghua.core.domain.model.action.SetText
import com.xm.zidonghua.core.domain.model.action.SystemAction
import com.xm.zidonghua.core.domain.model.action.intent.toAndroidIntent
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.state.ProcessingState

import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode
import com.xm.zidonghua.core.domain.model.action.Action
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import com.xm.zidonghua.core.domain.model.action.RepeatableGesture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Execute the actions of an event.
 *
 * @param androidExecutor the executor for the actions requiring an interaction with Android.
 * @param processingState the state of the current processing (counters, enabled events...).
 * @param randomize true to randomize the actions values a bit (positions, timers...), false to be precise.
 */
internal class ActionExecutor(
    private val androidExecutor: AndroidActionExecutor,
    private val processingState: ProcessingState,
    private val randomize: Boolean,
    unblockWorkaroundEnabled: Boolean = false,
    private val sceneExecutor: SceneActionExecutor? = null,
    private val strictExecution: Boolean = false,
    private val conditionSession: ((ConditionSet, RuleEvent, Boolean) -> FlowConditionSession)? = null,
    private val displaySize: () -> Point? = { null },
    val diagnosticRunId: Long = DiagnosticLog.context.run.takeIf { it != 0L } ?: DiagnosticLog.nextId(),
    private val randomSource: Random = Random.Default,
    private val runTrace: com.xm.zidonghua.core.processing.domain.RunTrace? = null,
) {
    var lastActivityLaunchNotice: ActivityLaunchStatus? = null
        private set

    // A navigation barrier belongs to this run, including the boundary between two rules.
    // Settle before the next input/condition; an explicit pause can cover the transition.
    private var pendingNavigation: DiagnosticContext? = null

    suspend fun awaitPendingNavigation(): Boolean {
        val parent = pendingNavigation ?: return false
        pendingNavigation = null
        withContext(DiagnosticContextElement(parent)) { androidExecutor.awaitSystemNavigation() }
        return true
    }

    fun clearPendingNavigation() { pendingNavigation = null }

    init {
        // Only a new top-level run owns this reset. A child scene shares the
        // executor, including its caller's notifications and input session.
        if (sceneExecutor?.isCallingScene != true) androidExecutor.resetState()
    }

    private fun randomFor(event: RuleEvent): Random? =
        if (event.isActionRandomizationEnabled(randomize)) randomSource else null

    @Volatile private var unblockGestureScheduler: UnblockGestureScheduler? =
        if (unblockWorkaroundEnabled) UnblockGestureScheduler()
        else null


    fun setInputBlockWorkaroundEnabled(enabled: Boolean) {
        if (enabled && unblockGestureScheduler == null) unblockGestureScheduler = UnblockGestureScheduler()
        else if (!enabled) unblockGestureScheduler = null
    }

    suspend fun onScenarioLoopFinished() {
        if (unblockGestureScheduler?.shouldTrigger() == true) {
            awaitPendingNavigation()
            withContext(Dispatchers.Main) {
                Log.i(TAG, "Injecting unblock gesture")
                androidExecutor.dispatchGesture(
                    GestureDescription.Builder().buildUnblockGesture()
                )
            }
        }
    }

    suspend fun executeActions(event: RuleEvent, results: ConditionsResults? = null) {
        val repetition = event.actionGroupRepetition
        if (repetition.mode == ActionGroupRepeatMode.ONCE) {
            executeActionList(event, event.actions, results)
            return
        }
        require(repetition.isComplete())
        if (repetition.mode == ActionGroupRepeatMode.COUNT) {
            repeat(repetition.count) {
                currentCoroutineContext().ensureActive()
                executeActionList(event, event.actions, results)
                kotlinx.coroutines.yield()
            }
        } else {
            createConditionSession(repetition.endConditions, event).use { session ->
                while (true) {
                    awaitPendingNavigation()
                    if (session.evaluate().fulfilled == true) break
                    currentCoroutineContext().ensureActive()
                    executeActionList(event, event.actions, results)
                    delay(repetition.checkIntervalMs)
                }
            }
        }
    }

    suspend fun executeAction(event: RuleEvent, action: Action, results: ConditionsResults? = null, reportedActions: List<Action>? = null) = DiagnosticLog.trace(DiagnosticOperation.ACTION, mapOf(DiagnosticMetric.KIND to action.diagnosticKind().code, DiagnosticMetric.CONFIG_FLAGS to if (event.isActionRandomizationEnabled(randomize)) 1L else 0L), sampled = !strictExecution, parent = DiagnosticLog.context.copy(run = diagnosticRunId, rule = event.priority, action = action.priority, mode = if (strictExecution) 1 else 0)) { diagnostic ->
        var resultReason = DiagnosticReason.NONE
        try {
        lastActivityLaunchNotice = null
        if (action !is Pause) awaitPendingNavigation()
        val random = randomFor(event)
        when (action) {
            is Click -> executeClick(event, action, results, random)
            is Swipe -> executeSwipe(action, random)
            is Pause -> executePause(action, random)
            is Intent -> executeIntent(event, action)
            is ToggleEvent -> executeToggleEvent(action)
            is ChangeCounter -> executeChangeCounter(action)
            is Notification -> executeNotification(event, action)
            is SystemAction -> executeSystemAction(action)
            is SetText -> executeSetText(action)
            is Touch -> executeTouch(action)
            is WaitCondition -> if (!executeWait(event, action)) resultReason = DiagnosticReason.TIMEOUT
            is ConditionalActionGroup -> executeConditionalGroup(event, action)
            is RunScene -> (sceneExecutor ?: throw AutomationExecutionException(DiagnosticReason.INVALID_CONFIGURATION, "场景执行环境不可用")).execute(action)
        }

        runTrace?.let { trace ->
            val reason = if (diagnostic.reason != DiagnosticReason.NONE) diagnostic.reason else resultReason
            val completed = diagnostic.outcome != DiagnosticOutcome.SKIPPED && diagnostic.outcome != DiagnosticOutcome.FAILED && diagnostic.outcome != DiagnosticOutcome.REJECTED
            if (reportedActions == null) trace.action(event, action, reason, completed)
            else reportedActions.forEach { trace.action(event, it, reason, completed) }
        }
        Unit
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            runTrace?.let { trace -> if (reportedActions == null) trace.action(event,action,DiagnosticReason.USER_OR_CALLER_CANCELLED,false) else reportedActions.forEach {trace.action(event,it,DiagnosticReason.USER_OR_CALLER_CANCELLED,false)} }
            throw cancelled
        } catch (failure: Exception) {
            runTrace?.let { trace ->
                val reason = (failure as? DiagnosticFailure)?.diagnosticReason ?: DiagnosticReason.EXCEPTION
                if (reportedActions == null) trace.action(event,action,reason,false) else reportedActions.forEach {trace.action(event,it,reason,false)}
            }
            throw failure
        }
}


    private fun createConditionSession(set: ConditionSet, event: RuleEvent, relativeToEntry: Boolean = true): FlowConditionSession =
        conditionSession?.invoke(set, event, relativeToEntry) ?: throw AutomationExecutionException(DiagnosticReason.INVALID_CONFIGURATION, "条件执行环境不可用")

    private suspend fun executeActionList(event: RuleEvent, actions: List<Action>, results: ConditionsResults?) {
        val execution = if (strictExecution || pendingNavigation != null || actions.any { it is SystemAction } ||
            !androidExecutor.canBatchTouchActions()) actions else {
            val random = randomFor(event)
            actions.combineTouchTimeline(pauseDuration = { pause ->
                checkNotNull(pause.pauseDuration).getPauseDurationMs(random).coerceAtLeast(0)
            })
        }
        var originalIndex = 0
        execution.forEachIndexed { index, action ->
            currentCoroutineContext().ensureActive()
            val represented = if (runTrace == null || execution === actions) null else {
                val nextId = execution.getOrNull(index + 1)?.id
                var end = originalIndex + 1
                while (end < actions.size && actions[end].id != nextId) end++
                actions.subList(originalIndex, end).also { originalIndex = end }
            }
            executeAction(event, action, results, represented)
        }
    }

    private suspend fun executeTouch(touch: Touch) {
        require(touch.isComplete())
        if (touch.referenceWidth != null) {
            val size = displaySize()
            if (size?.x != touch.referenceWidth || size?.y != touch.referenceHeight)
                throw AutomationExecutionException(DiagnosticReason.DISPLAY_CHANGED, "屏幕尺寸或方向与录制时不同，请确认位置或重新录制")
        }
        withContext(Dispatchers.Main.immediate) { androidExecutor.beginTouchPlaybackSession() }
        try {
            var completed = 0L
            while (touch.isRepeatInfinite || completed < touch.repeatCount) {
                currentCoroutineContext().ensureActive()
                if (!androidExecutor.dispatchTouchGesture(checkNotNull(touch.gesture)))
                    throw AutomationExecutionException(DiagnosticReason.SYSTEM_REJECTED, "系统未完成触摸手势，请重试或检查授权")
                completed++
                if (touch.repeatDelayMs > 0) delay(touch.repeatDelayMs)
            }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) { androidExecutor.endTouchPlaybackSession() }
        }
    }

    private suspend fun executeWait(event: RuleEvent, wait: WaitCondition): Boolean {
        require(wait.isComplete())
        val satisfied = createConditionSession(wait.conditionSet, event).use { session ->
            kotlinx.coroutines.withTimeoutOrNull(wait.timeoutMs) {
                while (session.evaluate().fulfilled != true) delay(wait.checkIntervalMs)
                true
            } == true
        }
        if (!satisfied) {
            DiagnosticLog.completeCurrent(DiagnosticOutcome.UNMET, DiagnosticReason.TIMEOUT)
            if (wait.onTimeout == WaitTimeoutBehavior.STOP)
                throw AutomationExecutionException(DiagnosticReason.TIMEOUT, "等待条件超时，后续动作已停止")
        }
        return satisfied
    }

    private suspend fun executeConditionalGroup(event: RuleEvent, group: ConditionalActionGroup) {
        require(group.isComplete())
        createConditionSession(group.conditionSet, event, relativeToEntry = false).use { session ->
            val results = session.evaluate()
            val fulfilled = results.fulfilled == true
            val branch = if (fulfilled) group.thenActions else group.elseActions
            DiagnosticLog.completeCurrent(if (fulfilled) DiagnosticOutcome.FULFILLED else DiagnosticOutcome.UNMET,
                if (fulfilled) DiagnosticReason.NONE else DiagnosticReason.CONDITIONS_UNMET)
            executeActionList(event.copy(conditions = group.conditionSet.conditions, conditionOperator = group.conditionSet.operator), branch,
                if (fulfilled) results else null)
        }
    }

    private suspend fun executeClick(event: RuleEvent, click: Click, results: ConditionsResults?, random: Random?) {
        val clickPath = when (click.positionType) {
            Click.PositionType.USER_SELECTED -> {
                click.position?.let { position ->
                    Path().apply { moveTo(position, random) }
                }
            }

            Click.PositionType.ON_DETECTED_CONDITION ->
                getOnConditionClickPath(event, click, results, random)
        } ?: run {
            DiagnosticLog.completeCurrent(DiagnosticOutcome.SKIPPED, DiagnosticReason.NO_CLICK_POSITION)
            check(!strictExecution) { "没有可用的点击位置，请重新检查条件" }
            return
        }

        val clickGesture = GestureDescription.Builder().buildSingleStroke(
            path = clickPath,
            durationMs = click.pressDuration!!,
            random = random,
        )

        executeRepeatedGesture(clickGesture, click)
    }

    private fun getOnConditionClickPath(event: RuleEvent, click: Click, results: ConditionsResults?, random: Random?): Path? {

        val result = when {
            event.conditionOperator == OR -> results?.getFirstScreenConditionDetectedResult()
            click.clickOnConditionId != null -> results?.getScreenConditionResult(
                click.clickOnConditionId!!.let { it.tempId ?: it.databaseId })
            else -> null
        }

        if (result == null || (strictExecution && (!result.haveBeenDetected || result.position == null))) {
            Log.w(TAG, "Click is invalid, can't execute")
            return null
        }

        return Path().apply {
            moveTo(
                position = Point(
                    (result.position?.x ?: 0) + (click.clickOffset?.x ?: 0),
                    (result.position?.y ?: 0) + (click.clickOffset?.y ?: 0),
                ),
                random = random,
            )
        }
    }

    /**
     * Execute the provided swipe.
     * @param swipe the swipe to be executed.
     */
    private suspend fun executeSwipe(swipe: Swipe, random: Random?) {
        val swipeGesture = GestureDescription.Builder().buildSingleStroke(
            path =
                if (swipe.from == null || swipe.to == null) {
                    DiagnosticLog.completeCurrent(DiagnosticOutcome.SKIPPED, DiagnosticReason.INVALID_CONFIGURATION); return
                }
                else Path().apply { line(swipe.from, swipe.to, random) },
            durationMs = swipe.swipeDuration!!,
            random = random,
        )

        executeRepeatedGesture(swipeGesture, swipe)
    }

    /**
     * Execute the provided pause.
     * @param pause the pause to be executed.
     */
    private suspend fun executeRepeatedGesture(gesture: GestureDescription, repetition: RepeatableGesture) {
        require(repetition.isRepeatConfigurationValid())
        var completed = 0L
        while (repetition.isRepeatInfinite || completed < repetition.repeatCount) {
            currentCoroutineContext().ensureActive()
            if (strictExecution) check(androidExecutor.dispatchGestureWithResult(gesture)) { "系统未完成手势，请重试" }
            else androidExecutor.dispatchGesture(gesture)
            completed++
            onScenarioLoopFinished()
            if (repetition.repeatDelayMs > 0) delay(repetition.repeatDelayMs)
        }
    }

    private suspend fun executePause(pause: Pause, random: Random?) {
        val duration = pause.pauseDuration!!.getPauseDurationMs(random)
        if (pendingNavigation == null) delay(duration)
        else coroutineScope {
            // Both waits remain cancellable; input resumes only when BOTH are complete.
            val navigation = async { awaitPendingNavigation() }
            delay(duration)
            navigation.await()
        }
    }

    /**
     * Execute the provided intent.
     * @param intent the intent to be executed.
     */
    private suspend fun executeIntent(event: RuleEvent, intent: Intent) {
        val request = ActivityLaunchRequest(
            trace = DiagnosticLog.context.trace.takeIf { it != 0L } ?: DiagnosticLog.nextId(), run = diagnosticRunId, rule = event.priority, action = intent.priority,
            mode = if (strictExecution) 1 else 0, advanced = intent.isAdvanced)
        if (!intent.isBroadcast) DiagnosticLog.record(
            DiagnosticEvent.LAUNCH_ACTION_ENTERED, request.metrics())
        val androidIntent = try { intent.toAndroidIntent() }
        catch (failure: Exception) {
            if (!intent.isBroadcast) {
                DiagnosticLog.record(DiagnosticEvent.LAUNCH_MAPPING_FAILED,
                    request.metrics() + (DiagnosticMetric.REASON to ActivityLaunchFailure.MALFORMED_CONFIGURATION.code), failure)
                throw ActivityLaunchException(com.xm.zidonghua.core.common.actions.ActivityLaunchResult(
                    request.trace, ActivityLaunchStatus.REJECTED, ActivityLaunchFailure.MALFORMED_CONFIGURATION))
            }
            throw failure
        }

        if (intent.isBroadcast) {
            withContext(Dispatchers.IO) {
                if (strictExecution) check(androidExecutor.sendBroadcastWithResult(androidIntent)) { "系统拒绝了广播请求" }
                else androidExecutor.sendBroadcast(androidIntent)
            }
            delay(INTENT_BROADCAST_DELAY)
        } else {
            val result = withContext(Dispatchers.Main) { androidExecutor.startActivityWithDiagnostics(androidIntent, request) }
            if (!result.accepted) throw ActivityLaunchException(result)
            delay(INTENT_START_ACTIVITY_DELAY)
            val observed = withContext(Dispatchers.Main) {
                if (intent.isAdvanced == false) androidExecutor.awaitActivityLaunchResult(request.trace)
                else androidExecutor.getActivityLaunchResult(request.trace)
            } ?: result
            lastActivityLaunchNotice = observed.notice
            if (observed.status == ActivityLaunchStatus.WINDOW_CHANGED || observed.status == ActivityLaunchStatus.WINDOW_UNAVAILABLE)
                DiagnosticLog.completeCurrent(DiagnosticOutcome.DISPATCHED,
                    if (observed.status == ActivityLaunchStatus.WINDOW_UNAVAILABLE) DiagnosticReason.UNSUPPORTED else DiagnosticReason.NONE)
            if (intent.isAdvanced == false && observed.status != ActivityLaunchStatus.TARGET_VISIBLE &&
                observed.status != ActivityLaunchStatus.WINDOW_CHANGED && observed.status != ActivityLaunchStatus.WINDOW_UNAVAILABLE)
                throw ActivityLaunchException(observed.copy(status = ActivityLaunchStatus.REJECTED,
                    failure = ActivityLaunchFailure.TARGET_NOT_OBSERVED))
        }
    }

    /**
     * Execute the provided toggle event.
     * @param toggleEvent the toggleEvent to be executed.
     */
    private fun executeToggleEvent(toggleEvent: ToggleEvent) {
        if (toggleEvent.toggleAll) {
            when (toggleEvent.toggleAllType) {
                ToggleEvent.ToggleType.ENABLE -> processingState.enableAll()
                ToggleEvent.ToggleType.DISABLE -> processingState.disableAll()
                ToggleEvent.ToggleType.TOGGLE -> processingState.toggleAll()
                null -> Unit
            }

            return
        }

        toggleEvent.eventToggles.forEach { eventToggle ->
            when (eventToggle.toggleType) {
                ToggleEvent.ToggleType.ENABLE -> processingState.enableEvent(eventToggle.targetEventId!!.let { it.tempId ?: it.databaseId })
                ToggleEvent.ToggleType.DISABLE -> processingState.disableEvent(eventToggle.targetEventId!!.let { it.tempId ?: it.databaseId })
                ToggleEvent.ToggleType.TOGGLE -> processingState.toggleEvent(eventToggle.targetEventId!!.let { it.tempId ?: it.databaseId })
            }
        }
    }

    /**
     * Execute the provided change counter.
     * @param changeCounter the changeCounter action to be executed.
     */
    private fun executeChangeCounter(changeCounter: ChangeCounter) {
        val oldValue = processingState.getCounterValue(changeCounter.counterName) ?: run {
            DiagnosticLog.completeCurrent(DiagnosticOutcome.SKIPPED, DiagnosticReason.COUNTER_MISSING); return
        }

        val operandValue = when (val operationValue = changeCounter.operationValue) {
            is CounterOperationValue.Counter -> processingState.getCounterValue(operationValue.value) ?: 0.0
            is CounterOperationValue.Number -> operationValue.value
        }

        processingState.setCounterValue(
            counterName = changeCounter.counterName,
            value = when (changeCounter.operation) {
                ChangeCounter.OperationType.ADD -> oldValue + operandValue
                ChangeCounter.OperationType.MINUS -> oldValue - operandValue
                ChangeCounter.OperationType.SET -> operandValue
            }
        )
    }

    private fun executeNotification(event: RuleEvent, notification: Notification) {
        val counters = buildMap {
            notification.messageText.findCounterReferences().forEach { counterName ->
                processingState.getCounterValue(counterName)?.let { counterValue ->
                    put(counterName, counterValue)
                }
            }
        }

        androidExecutor.postNotification(
            ActionNotificationRequest(
                actionId = notification.getValidId(),
                title = notification.name ?: "ZiDongHua",
                message = notification.messageText.replaceCounterReferences(counters),
                eventId = event.getValidId(),
                groupName = event.name,
                importance = notification.channelImportance,
            )
        )
    }

    private suspend fun executeSystemAction(action: SystemAction) {
        val globalAction = when (action.type) {
            SystemAction.Type.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            SystemAction.Type.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            SystemAction.Type.RECENT_APPS -> AccessibilityService.GLOBAL_ACTION_RECENTS
        }

        // performGlobalAction is a synchronous, thread-safe Binder request. A slow
        // system UI must not hold the overlay Looper while its controls switch mode.
        withContext(Dispatchers.IO) {
            check(androidExecutor.performGlobalActionWithResult(globalAction)) { "系统未完成导航操作，请重试" }
        }
        pendingNavigation = DiagnosticLog.context
        // Debugging promises that a completed step has settled before the user edits it.
        if (strictExecution) awaitPendingNavigation()
    }

    private suspend fun executeSetText(action: SetText) {
        val counters = buildMap {
            action.text.findCounterReferences().forEach { counterName ->
                processingState.getCounterValue(counterName)?.let { counterValue ->
                    put(counterName, counterValue)
                }
            }
        }

        withContext(Dispatchers.IO) {
            val text = action.text.replaceCounterReferences(counters)
            if (strictExecution) check(androidExecutor.writeTextOnFocusedItemWithResult(text, action.validateInput)) {
                "无法输入或提交文本，请先选中可编辑的输入框"
            } else androidExecutor.writeTextOnFocusedItem(text, action.validateInput)
        }
    }
}

/** Tag for logs. */
private const val TAG = "ActionExecutor"
/** Waiting delay after a start activity to avoid overflowing the system. */
private const val INTENT_START_ACTIVITY_DELAY = com.xm.zidonghua.core.base.timing.ExecutionTiming.ACTIVITY_START_BUFFER_MS
/** Waiting delay after a broadcast to avoid overflowing the system. */
private const val INTENT_BROADCAST_DELAY = com.xm.zidonghua.core.base.timing.ExecutionTiming.BROADCAST_BUFFER_MS
