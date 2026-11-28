/*
 * Copyright (C) 2025 Kevin Buzeau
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
package com.xm.zidonghua.core.processing.domain

import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason

import android.content.Context
import android.content.Intent
import com.xm.zidonghua.core.base.Dumpable
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.domain.model.DetectionState
import com.xm.zidonghua.core.processing.domain.model.ConditionTestResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Handles the smart scenario processing. */
interface SmartProcessingRepository : Dumpable {

    /** Transient results produced only while testing a single screen condition. */
    val conditionTestResults: Flow<ConditionTestResult?>

    /** Unique identifier of the scenario that will be/is processed. Set with [setScenarioId]. */
    val scenarioId: StateFlow<Identifier?>

    /**
     * Tells if the detection can be started or not.
     * It requires at least one event enabled on start in the current scenario to be started.
     */
    val canStartDetection: Flow<Boolean>

    /** State of the scenario processing.*/
    val detectionState: Flow<DetectionState>

    /** Failed actions stop the current execution and report a privacy-safe fixed reason. */
    val executionError: Flow<DiagnosticReason?>
    fun clearExecutionError()

    /** @return the unique identifier of the scenario that will be/is processed. */
    fun getScenarioId(): Identifier?

    /** True while a run is preparing or executing, so all entry points can cancel pending work. */
    fun isRunning(): Boolean

    /**
     * Set the scenario to be processed.
     *
     * @param identifier the unique identifier for the scenario.
     * @param markAsUsed true if the scenario should be marked as used in database. Useful to filter try scenarios and
     * other temp scenario use cases.
     */
    fun setScenarioId(identifier: Identifier, markAsUsed: Boolean = false)

    /**
     * Set the callback upon Android Media Projection errors.
     *
     * @param handler the callback to be called.
     */
    fun setProjectionErrorHandler(handler: () -> Unit)

    /**
     * Start the screen recording.
     * This should be called after requesting the media projection permission to the user. Ignored if the detection
     * state is different than [DetectionState.INACTIVE].
     *
     * @param resultCode the result code provided by the media projection permission request.
     * @param data the result data provided by the media projection permission request.
     */
    val isScreenCaptureStarted: Flow<Boolean>

    fun prepareWithoutScreenRecord()

    fun startScreenRecord(resultCode: Int, data: Intent)

    /**
     * Start the processing for the current [Scenario].
     * Ignored unless the engine is ready, with capture when required. Duplicate starts are rejected.
     *
     * @param context the Android context.
     */
    suspend fun startDetection(context: Context)

    /** A session's controls acknowledge their own presentation; the engine never owns Android views. */
    fun setStartPresentation(owner: Any, awaitReady: (suspend () -> Boolean)?)

    /** Await the current session's cached presentation acknowledgement, if it has visible controls. */
    suspend fun awaitStartPresentation(): Boolean

    fun setInputBlockWorkaroundEnabled(enabled: Boolean)

    /** Cancel configuration loading, initialization or execution of the current [Scenario]. */
    fun stopDetection()

    /**
     * Stop recording and processing, including pending startup and state transitions.
     * @return the job completing resource cleanup, or null if recording was already stopped.
     */
    fun stopScreenRecord(): Job?

    /** Starts paused, using editor drafts and independent runtime counters. Never persists edits. */
    fun startRuleDebug(context: Context, scenario: Scenario, events: List<RuleEvent>, counters: List<Counter>, session: RuleDebugSession)

    /**
     * Creates a dedicated scenario containing only an [RuleEvent] with the [ScreenCondition] to be tested.
     *
     * @param context the Android context.
     * @param scenario the original scenario containing the condition to test
     * @param condition the condition to be tested.
     */
    suspend fun tryScreenCondition(context: Context, scenario: Scenario, condition: ScreenCondition)

    /**
     * Creates a dedicated scenario containing only an Event with the [Action] to be tested.
     *
     * @param context the Android context.
     * @param scenario the original scenario containing the condition to test
     * @param action the action to be tested.
     */
    suspend fun tryAction(context: Context,  scenario: Scenario, action: Action)
}
