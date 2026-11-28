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
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.model.condition.ConditionSet
import android.content.Context
import com.xm.zidonghua.core.domain.model.action.RunScene
import android.graphics.Bitmap

import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.state.ProcessingState
import com.xm.zidonghua.core.processing.data.scaling.ScalingManager
import com.xm.zidonghua.core.processing.domain.SmartProcessingListener
import com.xm.zidonghua.core.processing.domain.RuleDebugSkipReason

import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext

/**
 * Process a screen image and tries to detect the list of [RuleEvent] on it.
 *
 * @param imageDetector the detector for images.
 * @param randomize true to randomize the actions values a bit to avoid being taken for a bot.
 * @param rules the list of scenario events to be detected.
 * @param bitmapSupplier provides the conditions bitmaps.
 * @param androidExecutor execute the actions requiring an interaction with Android.
 * @param onStopRequested called when an end condition of the scenario have been reached or all events are disabled.
 * @param progressListener the object to notify for detection progress. Can be null if not required.
 */
internal class ScenarioProcessor(

    private val imageDetector: ImageDetector?,
    private val scalingManager: ScalingManager,
    private val randomize: Boolean,
    rules: List<RuleEvent>,
    counters: List<Counter>,
    private val bitmapSupplier: suspend (String, Int, Int) -> Bitmap?,
    private val androidExecutor: AndroidActionExecutor,
    unblockWorkaroundEnabled: Boolean = false,
    private val onStopRequested: () -> Unit,
    private val progressListener: SmartProcessingListener?,
    sceneExecutor: SceneActionExecutor? = null,
    private val strictExecution: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeZone: () -> java.util.TimeZone = java.util.TimeZone::getDefault,
    private val frames: suspend () -> Bitmap? = { null },
    randomSource: kotlin.random.Random = kotlin.random.Random.Default,
    private val runTrace: com.xm.zidonghua.core.processing.domain.RunTrace? = null,
    private val executionCount: Int = 1,
    private val isExecutionInfinite: Boolean = false,
) {

    private val completedExecutions = mutableMapOf<Long, Long>()
    private val hasInitialRules = rules.any { it.enabledOnStart }
    var sceneRound: Long = 1
        private set
    var completedSceneRounds: Long = 0
        private set
    private var roundCompletionRecorded = false

    /** A complete scene round is distinct from a scan, which may only skip unmet conditions. */
    fun completeSceneRoundIfFinished(): Boolean {
        if (!processingState.areAllEventsDisabled()) return false
        if (hasInitialRules && !roundCompletionRecorded) {
            roundCompletionRecorded = true
            if (completedSceneRounds < Long.MAX_VALUE) completedSceneRounds++
            runTrace?.sceneRoundCompleted()
            DiagnosticLog.record(com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent.SCENE_ROUND_COMPLETED,
                mapOf(DiagnosticMetric.RUN to diagnosticRunId, DiagnosticMetric.COUNT to completedSceneRounds))
        }
        return true
    }

    val canStartNextSceneRound: Boolean get() = hasInitialRules && roundCompletionRecorded &&
        (isExecutionInfinite || completedSceneRounds < executionCount)

    fun startNextSceneRound(): Boolean {
        if (!processingState.areAllEventsDisabled() || !canStartNextSceneRound) return false
        clearDebugFlowConditions(); debugResults = null; debugIterationActive = false
        completedExecutions.clear(); nextRuleIndex = 0
        processingState.resetForSceneRound()
        if (sceneRound < Long.MAX_VALUE) sceneRound++
        roundCompletionRecorded = false
        return true
    }
    // A fresh frame resumes the current round instead of restarting at the highest priority rule.
    private var nextRuleIndex = 0

    /** Handle the processing state of the scenario. */
    internal val processingState: ProcessingState = ProcessingState(
        rules = rules,
        counters = counters,
        timersState = com.xm.zidonghua.core.processing.data.processor.state.TimersState(rules, clock, timeZone),
        clock = clock,
        cooldownState = com.xm.zidonghua.core.processing.data.processor.state.CooldownsState(clock),
    )
    private val needsStableScreenFrame = rules.any { event ->
        event.conditions.any { it is ScreenCondition }
    } && rules.any { event -> event.allActions().any { it is RunScene || it.allConditions().any { condition -> condition is ScreenCondition } } }

    /** Check conditions and tell if they are fulfilled. */
    private val conditionsVerifier = ConditionsVerifier(
        state = processingState,
        imageDetector = imageDetector,
        scalingManager = scalingManager,
        bitmapSupplier = bitmapSupplier,
        progressListener = progressListener,
        clock = clock,
    )
    /** Execute the detected event actions. */
    private val actionExecutor = ActionExecutor(
        androidExecutor = androidExecutor,
        processingState = processingState,
        randomize = randomize,
        unblockWorkaroundEnabled = unblockWorkaroundEnabled,
        sceneExecutor = sceneExecutor,
        strictExecution = strictExecution,
        randomSource = randomSource,
        runTrace = runTrace,
        displaySize = scalingManager::currentDisplaySize,
        conditionSession = { set, event, local -> FlowConditionSession(set, event, processingState, imageDetector, scalingManager, bitmapSupplier, frames, clock, relativeToEntry = local) },
    )
    val lastActivityLaunchNotice get() = actionExecutor.lastActivityLaunchNotice
    val diagnosticRunId get() = actionExecutor.diagnosticRunId
    private val launchRules = processingState.getRules().filter { event ->
        event.actions.any { it is Intent && !it.isBroadcast }
    }.map { it.getValidId() }.toMutableSet()
    private val loggedLaunchGates = mutableMapOf<Long, Long>()
    private fun logLaunchGate(event: RuleEvent, code: Long, debug: Boolean = false) {
        if (!debug) runTrace?.gate(event, when (code) {
            1L -> DiagnosticReason.DISABLED; 2L -> DiagnosticReason.LIMIT_REACHED; 3L -> DiagnosticReason.COOLDOWN
            4L -> DiagnosticReason.CONDITIONS_UNMET; else -> DiagnosticReason.NONE
        })
        DiagnosticLog.begin(DiagnosticOperation.RULE, mapOf(DiagnosticMetric.COUNT to event.conditions.size.toLong()),
            sampled = !debug, parent = DiagnosticLog.context.copy(run = actionExecutor.diagnosticRunId, rule = event.priority,
                mode = if (debug) 1 else 0)).finish(if (code == 0L) DiagnosticOutcome.FULFILLED else DiagnosticOutcome.UNMET,
            when (code) { 1L -> DiagnosticReason.DISABLED; 2L -> DiagnosticReason.LIMIT_REACHED; 3L -> DiagnosticReason.COOLDOWN
                4L -> DiagnosticReason.CONDITIONS_UNMET; else -> DiagnosticReason.NONE })
        if (event.getValidId() !in launchRules || loggedLaunchGates.put(event.getValidId(), code) == code) return
        DiagnosticLog.record(
            DiagnosticEvent.LAUNCH_RULE_GATE, mapOf(
                DiagnosticMetric.RUN to actionExecutor.diagnosticRunId,
                DiagnosticMetric.RULE to event.priority.toLong(),
                DiagnosticMetric.REASON to code,
                DiagnosticMetric.MODE to if (debug) 1L else 0L))
    }

    suspend fun awaitChange() = processingState.awaitChange()
    suspend fun awaitPendingNavigation() = actionExecutor.awaitPendingNavigation()

    fun setInputBlockWorkaroundEnabled(enabled: Boolean) = actionExecutor.setInputBlockWorkaroundEnabled(enabled)

    fun onScenarioStart(context: Context) {
        processingState.onProcessingStarted(context)
    }

    fun onScenarioEnd() {
        actionExecutor.clearPendingNavigation()
        clearDebugFlowConditions()
        processingState.clearIterationState()
        processingState.onProcessingStopped()
    }

    private var debugResults: ConditionsResults? = null
    private var debugIterationActive = false
    fun updateDebugCounters(counters: List<Counter>) = processingState.addMissingCounters(counters)

    /** Same admission and completion bookkeeping as regular execution, without running any action. */
    fun ruleSkipReason(event: RuleEvent): RuleDebugSkipReason? = when {
        !event.isRepeatInfinite && (completedExecutions[event.getValidId()] ?: 0L) >= event.repeatCount -> {
            processingState.disableEvent(event.getValidId())
            RuleDebugSkipReason.LIMIT
        }
        !processingState.isEventEnabled(event.getValidId()) -> RuleDebugSkipReason.DISABLED
        processingState.isCooldownRunning(event) -> RuleDebugSkipReason.COOLDOWN
        else -> null
    }

    fun endDebugRound() {
        clearDebugFlowConditions()
        processingState.clearIterationState()
        debugIterationActive = false
        debugResults = null
    }

    fun completeDebugRule(event: RuleEvent) {
        completeRule(event, checkNotNull(debugResults))
        clearDebugFlowConditions()
    }

    private var debugRepetitionSession: FlowConditionSession? = null
    private var debugRepetitionOwner: Pair<com.xm.zidonghua.core.base.identifier.Identifier, ConditionSet>? = null
    private var debugBranchConditions: ConditionSet? = null
    private var debugBranchResults: ConditionsResults? = null
    private fun clearDebugFlowConditions() {
        debugRepetitionSession?.close(); debugRepetitionSession = null; debugRepetitionOwner = null
        debugBranchConditions = null; debugBranchResults = null
    }

    suspend fun evaluateDebugFlowConditions(event: RuleEvent, set: ConditionSet, persistent: Boolean): Pair<Boolean, List<com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult>> {
        val factory = { FlowConditionSession(set, event, processingState, imageDetector, scalingManager, bitmapSupplier, frames, clock, relativeToEntry = persistent) }
        val results = if (persistent) {
            if (debugRepetitionOwner != (event.id to set)) {
                debugRepetitionSession?.close(); debugRepetitionSession = factory(); debugRepetitionOwner = event.id to set
            }
            checkNotNull(debugRepetitionSession).evaluate()
        } else factory().use { it.evaluate() }.also { debugBranchConditions = set; debugBranchResults = it }
        return (results.fulfilled == true) to results.getAllConditionsResults()
    }

    private fun completeRule(event: RuleEvent, results: ConditionsResults) {
        runTrace?.ruleCompleted(event)
        val completed = (completedExecutions[event.getValidId()] ?: 0L).let { if (it == Long.MAX_VALUE) it else it + 1 }
        completedExecutions[event.getValidId()] = completed
        if (!event.isRepeatInfinite && completed >= event.repeatCount) processingState.disableEvent(event.getValidId())
        results.getAllTriggerConditionsResults().filter { it.isFulfilled }.forEach { result ->
            val timer = result.condition as? TriggerCondition.OnTimerReached
            if (timer?.isScheduled == true) processingState.consumeScheduledTimer(timer, result.scheduledOccurrenceMs)
            else if (timer != null && !timer.restartWhenReached) processingState.setTimerToDisabled(timer.getValidId())
        }
        if (event.conditions.isNotEmpty() && event.conditions.all { it is TriggerCondition.OnTimerReached && !it.isScheduled && !it.restartWhenReached })
            processingState.disableEvent(event.getValidId())
        if (processingState.isEventEnabled(event.getValidId())) processingState.startCooldownIfNeeded(event)
    }

    suspend fun checkDebugConditions(event: RuleEvent, screenFrame: Bitmap?, preserveIteration: Boolean = false): Pair<Boolean, List<com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult>> {
        clearDebugFlowConditions()
        if (event.actions.any { it is Intent && !it.isBroadcast }) launchRules.add(event.getValidId())
        if (!preserveIteration || !debugIterationActive) processingState.beginIteration()
        else processingState.refreshDebugIteration()
        debugIterationActive = preserveIteration
        var frameSet = false
        scalingManager.prepareConditions(event.conditions.filterIsInstance<ScreenCondition>())
        conditionsVerifier.beginFrame(null)
        try {
            if (event.conditions.any { it is ScreenCondition }) {
                checkNotNull(screenFrame) { "未取得屏幕画面，请重试" }
                checkNotNull(imageDetector).setScreenBitmap(screenFrame)
                frameSet = true
            }
            debugResults = if (event.conditions.isEmpty()) ConditionsResults().apply { setFulfilledState(true) }
            else withContext(DiagnosticContextElement(DiagnosticLog.context.copy(run = actionExecutor.diagnosticRunId, rule = event.priority, mode = 1))) {
                conditionsVerifier.verifyConditions(event.conditionOperator, event.conditions, checkAll = true)
            }
            logLaunchGate(event, if (debugResults?.fulfilled == true) 0 else 4, true)
            return (debugResults?.fulfilled == true) to debugResults!!.getAllConditionsResults()
        } finally {
            if (frameSet) imageDetector?.releaseScreenBitmap(checkNotNull(screenFrame))
            if (!preserveIteration) processingState.clearIterationState()
        }
    }

    suspend fun executeDebugAction(event: RuleEvent, action: com.xm.zidonghua.core.domain.model.action.Action) {
        check(event.isActionCompatible(action)) { "动作配置不完整或与条件不兼容" }
        actionExecutor.executeAction(event, action, if (event.conditions == debugBranchConditions?.conditions) debugBranchResults else debugResults)
    }

    /**
     * Continue a fair, ordered round of rules, optionally using a fresh screen image.
     *
     * @param screenFrame the bitmap containing the current screen display.
     *
     * @return whether an action group completed during this call.
     */
    suspend fun process(screenFrame: Bitmap? = null, frameSequence: Long? = null): Boolean {
        // No more events enabled, there is nothing more to do. Stop the detection.
        if (completeSceneRoundIfFinished() && !startNextSceneRound()) {
            onStopRequested()
            return false
        }

        if (nextRuleIndex == 0) processingState.beginIteration()
        var executed = false
        try {
            executed = processScreenEvents(screenFrame, frameSequence)
        } finally {
            if (nextRuleIndex == 0) processingState.clearIterationState()
        }

        completeSceneRoundIfFinished()
        // Loop is completed
        actionExecutor.onScenarioLoopFinished()

        return executed
    }

    private suspend fun processScreenEvents(screenFrame: Bitmap?, frameSequence: Long?): Boolean {
        var executed = false
        // The recorder reuses its buffer. An inline wait may acquire newer frames while this iteration is still checking events.
        var iterationFrame = screenFrame
        var ownedIterationFrame: Bitmap? = null
        var frameSet = false
        fun retainIterationFrame() {
            if (needsStableScreenFrame && ownedIterationFrame == null) {
                iterationFrame = checkNotNull(iterationFrame).copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw AutomationExecutionException(DiagnosticReason.FRAME_UNAVAILABLE, "未取得屏幕画面")
                ownedIterationFrame = iterationFrame
            }
        }
        conditionsVerifier.beginFrame(frameSequence) {
            if (!frameSet) {
                retainIterationFrame()
                checkNotNull(imageDetector).setScreenBitmap(checkNotNull(iterationFrame))
                frameSet = true
            }
        }
        try {
            // Check all events
            val rules = processingState.getRules()
            for (index in nextRuleIndex until rules.size) {
                val screenEvent = rules[index]
                val skipped = ruleSkipReason(screenEvent)
                if (skipped != null) {
                    logLaunchGate(screenEvent, when (skipped) {
                        RuleDebugSkipReason.DISABLED -> 1L; RuleDebugSkipReason.LIMIT -> 2L; RuleDebugSkipReason.COOLDOWN -> 3L
                    })
                    continue
                }

                if (!strictExecution && screenEvent.conditions.isEmpty() && screenEvent.actions.any { it is Touch } &&
                    androidExecutor.canBatchTouchActions() && screenEvent.canShareTouchTimeline()) {
                    val chain = rules.subList(index, rules.size).takeWhile { candidate ->
                        candidate.canShareTouchTimeline() && ruleSkipReason(candidate) == null &&
                            candidate.isActionRandomizationEnabled(randomize) == screenEvent.isActionRandomizationEnabled(randomize)
                    }
                    if (chain.size > 1) {
                        actionExecutor.executeActions(screenEvent.copy(actions = chain.flatMap { it.actions }))
                        val success = ConditionsResults().apply { setFulfilledState(true) }
                        chain.forEach { rule ->
                            logLaunchGate(rule, 0)
                            completeRule(rule, success)
                            progressListener?.onEventActionsExecuted(rule, emptyList())
                        }
                        nextRuleIndex = if (index + chain.size < rules.size) index + chain.size else 0
                        return true
                    }
                }
                if (screenEvent.conditions.isNotEmpty() && actionExecutor.awaitPendingNavigation() &&
                    screenEvent.conditions.any { it is ScreenCondition }) {
                    // The frame supplied to this iteration predates the navigation barrier.
                    // Reacquire it only after settling, rather than matching stale pixels.
                    if (frameSet) {
                        imageDetector?.releaseScreenBitmap(checkNotNull(iterationFrame))
                        frameSet = false
                    }
                    ownedIterationFrame?.recycle()
                    ownedIterationFrame = null
                    iterationFrame = frames() ?: throw AutomationExecutionException(
                        DiagnosticReason.FRAME_UNAVAILABLE, "未取得导航后的屏幕画面")
                    retainIterationFrame()
                    conditionsVerifier.beginFrame(null) {
                        if (!frameSet) {
                            checkNotNull(imageDetector).setScreenBitmap(checkNotNull(iterationFrame))
                            frameSet = true
                        }
                    }
                }
                scalingManager.prepareConditions(screenEvent.conditions.filterIsInstance<ScreenCondition>())
                progressListener?.onEventProcessingStarted(screenEvent)
                val results = if (screenEvent.conditions.isEmpty()) ConditionsResults().apply { setFulfilledState(true) }
                else withContext(DiagnosticContextElement(DiagnosticLog.context.copy(run = actionExecutor.diagnosticRunId, rule = screenEvent.priority))) {
                    conditionsVerifier.verifyConditions(operator = screenEvent.conditionOperator, conditions = screenEvent.conditions)
                }

                progressListener?.onEventProcessingCompleted(screenEvent, results.fulfilled == true, results.getAllConditionsResults())
                logLaunchGate(screenEvent, if (results.fulfilled == true) 0 else 4)
                if (results.fulfilled == true) {
                    // An inline wait can request more frames through the same reusable capture buffer.
                    if (screenEvent.actions.any { it is RunScene }) retainIterationFrame()
                    // Inline conditions borrow the capture buffer; unrelated actions keep pixel recognition cached.
                    if (screenEvent.actions.any { action -> action.allConditions().any { it is ScreenCondition } || action is RunScene } ||
                        screenEvent.actionGroupRepetition.endConditions.conditions.any { it is ScreenCondition }) {
                        if (frameSet) {
                            imageDetector?.releaseScreenBitmap(checkNotNull(iterationFrame)); frameSet = false
                        }
                        conditionsVerifier.beginFrame(null) {
                            if (!frameSet) {
                                checkNotNull(imageDetector).setScreenBitmap(checkNotNull(iterationFrame)); frameSet = true
                            }
                        }
                    }
                    actionExecutor.executeActions(screenEvent, results)
                    executed = true
                    completeRule(screenEvent, results)
                    progressListener?.onEventActionsExecuted(screenEvent, results.getAllConditionsResults())
                    if (!screenEvent.keepDetecting) {
                        nextRuleIndex = if (index + 1 < rules.size) index + 1 else 0
                        return true
                    }
                }

                // Stop processing if requested
                yield()
            }
            nextRuleIndex = 0
        } finally {
            conditionsVerifier.endFrame()
            // We are done processing this frame, release it
            try {
                if (frameSet) checkNotNull(imageDetector).releaseScreenBitmap(checkNotNull(iterationFrame))
            } finally {
                ownedIterationFrame?.recycle()
            }
        }
        return executed
    }
}

private fun RuleEvent.canShareTouchTimeline(): Boolean = conditions.isEmpty() && !isRepeatInfinite && repeatCount == 1 &&
    actionGroupRepetition.mode == com.xm.zidonghua.core.domain.model.event.ActionGroupRepeatMode.ONCE &&
    actions.isNotEmpty() && actions.all { it.isComplete() && (it is Touch || it is Pause) } && actions.any { it is Touch }
