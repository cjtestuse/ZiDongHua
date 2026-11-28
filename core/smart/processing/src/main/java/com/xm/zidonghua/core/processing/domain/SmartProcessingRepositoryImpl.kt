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
@file:JvmName("SmartProcessingRepositoryKt")

package com.xm.zidonghua.core.processing.domain

import com.xm.zidonghua.core.base.diagnostics.*
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log

import com.xm.zidonghua.core.base.addDumpTabulationLvl
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.Main
import com.xm.zidonghua.core.base.dumpWithTimeout
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.data.DetectorEngine
import com.xm.zidonghua.core.processing.data.DetectorState
import com.xm.zidonghua.core.processing.domain.model.DetectionState
import com.xm.zidonghua.core.processing.domain.model.toDetectionState
import com.xm.zidonghua.core.processing.domain.trying.ActionTry
import com.xm.zidonghua.core.processing.domain.trying.ScreenConditionTry
import com.xm.zidonghua.core.processing.domain.trying.ScenarioTry

import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex

import java.io.PrintWriter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
internal class SmartProcessingRepositoryImpl @Inject constructor(
    @ApplicationContext context: Context,
    @Dispatcher(Main) private val mainDispatcher: CoroutineDispatcher,
    @Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    private val scenarioRepository: IRepository,
    private val detectorEngine: DetectorEngine,
): SmartProcessingRepository {

    private val coroutineScopeMain: CoroutineScope =
        CoroutineScope(SupervisorJob() + mainDispatcher)
    private val coroutineScopeIo: CoroutineScope =
        CoroutineScope(SupervisorJob() + ioDispatcher)

    private val wakeLock: PowerManager.WakeLock =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).let { powerManager ->
            @Suppress("DEPRECATION") // Deprecated except for use case without a layout
            powerManager.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "ZiDongHua::Detection").apply {
                setReferenceCounted(false)
            }
        }

    private var projectionErrorHandler: (() -> Unit)? = null

    /** Stop the detection automatically after selected delay */
    private var autoStopJob: Job? = null
    private val startMutex = Mutex()
    private val loadingConfiguration = MutableStateFlow(false)
    @Volatile private var configurationStartJob: Job? = null
    private class StartPresentation(val owner: Any, val awaitReady: suspend () -> Boolean)
    @Volatile private var startPresentation: StartPresentation? = null

    override fun setStartPresentation(owner: Any, awaitReady: (suspend () -> Boolean)?) {
        if (awaitReady == null && startPresentation?.owner !== owner) return
        configurationStartJob?.cancel()
        startPresentation = awaitReady?.let { StartPresentation(owner, it) }
    }

    override suspend fun awaitStartPresentation(): Boolean = withContext(mainDispatcher) {
        if (!isRunning()) return@withContext true
        val presentation = startPresentation
        presentation?.awaitReady?.invoke() != false && startPresentation === presentation
    }

    private val _scenarioId: MutableStateFlow<Identifier?> = MutableStateFlow(null)
    override val scenarioId: StateFlow<Identifier?> = _scenarioId

    override val conditionTestResults = detectorEngine.conditionTestResults

    override fun clearExecutionError() = detectorEngine.clearExecutionError()

    override val executionError: Flow<DiagnosticReason?> = detectorEngine.executionError

    override val detectionState: Flow<DetectionState> = detectorEngine.state
        .combine(loadingConfiguration) { state, loading ->
            if (loading) DetectionState.STARTING else state.toDetectionState()
        }.filterNotNull()
        .distinctUntilChanged()

    private val shouldKeepScreenOn: Flow<Boolean> = _scenarioId
        .combine(detectionState) { id, state ->
            id ?: return@combine false
            val scenario = scenarioRepository.getScenario(id.databaseId) ?: return@combine false

            state == DetectionState.DETECTING && scenario.keepScreenOn
        }
        .distinctUntilChanged()

    override val canStartDetection: Flow<Boolean> = scenarioId
        .filterNotNull()
        .flatMapLatest { scenarioRepository.getRulesFlow(it.databaseId) }
        // Recorded gestures can contain thousands of samples; do not revalidate them on each UI state change.
        .map { events -> events.any { it.enabledOnStart && it.isComplete() } }
        .flowOn(ioDispatcher)
        .combine(detectionState) { hasExecutableRule, state ->
            if (state == DetectionState.INACTIVE || state == DetectionState.ERROR_NO_NATIVE_LIB)
                return@combine false

            hasExecutableRule
        }

    init {
        shouldKeepScreenOn.onEach(::updateWakeLockState).launchIn(coroutineScopeIo)
    }

    override fun setScenarioId(identifier: Identifier, markAsUsed: Boolean) {
        if (_scenarioId.value != identifier) configurationStartJob?.cancel()
        _scenarioId.value = identifier

        if (markAsUsed) {
            coroutineScopeIo.launch { scenarioRepository.markAsUsed(identifier) }
        }
    }

    override fun setProjectionErrorHandler(handler: () -> Unit) {
        projectionErrorHandler = handler
    }

    override fun getScenarioId(): Identifier? = _scenarioId.value

    override fun isRunning(): Boolean =
        loadingConfiguration.value || detectorEngine.state.value in setOf(DetectorState.STARTING, DetectorState.DETECTING)

    override val isScreenCaptureStarted: Flow<Boolean> = detectorEngine.screenCaptureStarted

    override fun prepareWithoutScreenRecord() = detectorEngine.prepareWithoutScreenRecord()

    override fun startScreenRecord(resultCode: Int, data: Intent) {
        detectorEngine.startScreenRecord(resultCode, data) {
            coroutineScopeMain.launch { projectionErrorHandler?.invoke() }
        }
    }

    override suspend fun startDetection(context: Context) {
        if (!startMutex.tryLock()) {
            DiagnosticLog.begin(DiagnosticOperation.EXECUTION_START, sampled = false)
                .finish(DiagnosticOutcome.REJECTED, DiagnosticReason.BUSY)
            return
        }
        if (detectorEngine.state.value !in setOf(DetectorState.READY, DetectorState.RECORDING)) {
            startMutex.unlock()
            DiagnosticLog.begin(DiagnosticOperation.EXECUTION_START, sampled = false)
                .finish(DiagnosticOutcome.REJECTED, DiagnosticReason.BUSY)
            return
        }
        configurationStartJob = currentCoroutineContext()[Job]
        val presentation = startPresentation
        loadingConfiguration.value = true
        try {
            DiagnosticLog.trace(DiagnosticOperation.EXECUTION_START, sampled = false) { diagnostic ->
                val id = scenarioId.value?.databaseId
                if (id == null) {
                    diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.NOT_FOUND)
                    return@trace
                }
                val loaded = withContext(ioDispatcher) {
                    val scenario = scenarioRepository.getScenario(id) ?: return@withContext null
                    val events = scenarioRepository.getRules(id)
                    // A summary is optional and read-only; start never scans called scenes for timing advice.
                    val timing = com.xm.zidonghua.core.domain.timing.TimingAnalysisCache.get(scenario.id)
                    DiagnosticLog.record(DiagnosticEvent.TIMING_REVIEW_USED, mapOf(
                        DiagnosticMetric.COUNT to (timing?.pending?.toLong() ?: -1L),
                        DiagnosticMetric.FLAGS to if (timing == null) -1L else if (timing.complete) 1L else 0L))
                    // No configuration decoding or completeness traversal belongs on the UI thread.
                    if (!scenario.isExecutionLimitValid() || events.none { it.enabledOnStart && it.isComplete() }) {
                        DiagnosticLog.record(DiagnosticEvent.RULE_START_SKIPPED,
                            mapOf(DiagnosticMetric.COUNT to events.size.toLong(), DiagnosticMetric.REASON to 1L))
                        return@withContext null
                    }
                    Triple(scenario, events, scenarioRepository.getCounters(id))
                }
                if (loaded == null) {
                    diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
                    return@trace
                }
                // Serialize the final handoff with menu/notification cancellation, after cancellable IO.
                withContext(mainDispatcher) {
                    currentCoroutineContext().ensureActive()
                    // A visible control session must acknowledge its own presented state.
                    // Closing/replacing that session cancels the same pending request.
                    diagnostic.phase(DiagnosticPhase.WAITING_FOR_FRAME)
                    if (presentation?.awaitReady?.invoke() == false) {
                        diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.UI_NOT_READY)
                        detectorEngine.rejectStart(DiagnosticReason.UI_NOT_READY)
                        return@withContext
                    }
                    currentCoroutineContext().ensureActive()
                    if (scenarioId.value?.databaseId != id || startPresentation !== presentation) {
                        diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.STALE_SESSION)
                        return@withContext
                    }
                    val (scenario, events, counters) = loaded
                    diagnostic.phase(DiagnosticPhase.EXECUTING)
                    autoStopJob?.cancel()
                    autoStopJob = null
                    detectorEngine.startDetection(context, scenario, events, counters)
                    if (!scenario.isDurationInfinite && detectorEngine.state.value in setOf(DetectorState.STARTING, DetectorState.DETECTING)) autoStopJob = coroutineScopeIo.launch {
                        delay(Duration.parse("${scenario.maxDurationMin}m"))
                        stopDetectionWithReason(DiagnosticReason.DURATION_LIMIT)
                    }
                }
            }
        } finally {
            configurationStartJob = null
            loadingConfiguration.value = false
            startMutex.unlock()
        }
    }

    override fun setInputBlockWorkaroundEnabled(enabled: Boolean) = detectorEngine.setInputBlockWorkaroundEnabled(enabled)

    override fun startRuleDebug(context: Context, scenario: Scenario, events: List<RuleEvent>,
        counters: List<com.xm.zidonghua.core.domain.model.counter.Counter>, session: RuleDebugSession) {
        autoStopJob?.cancel()
        autoStopJob = null
        val target = session.initialEvent.copy(enabledOnStart = true)
        session.updateCounters(counters)
        val draft = if (session.state.value.mode == RuleDebugMode.SINGLE)
            events.filterNot { it.id == target.id } + target else events
        detectorEngine.startDetection(context, scenario, draft, counters,
            debugSession = session)
    }

    override fun stopDetection() = stopDetectionWithReason(DiagnosticReason.USER_OR_CALLER_CANCELLED)

    private fun stopDetectionWithReason(reason: DiagnosticReason) {
        configurationStartJob?.cancel()
        detectorEngine.stopDetection(reason)
        autoStopJob?.cancel()
        autoStopJob = null
    }

    override fun stopScreenRecord(): Job? {
        configurationStartJob?.cancel()
        projectionErrorHandler = null
        autoStopJob?.cancel()
        autoStopJob = null

        _scenarioId.value = null
        return detectorEngine.stopScreenRecord()
    }

    override suspend fun tryScreenCondition(context: Context, scenario: Scenario, condition: ScreenCondition) {
        val counters = scenarioRepository.getCounters(scenario.id.databaseId)
        val triedElement = ScreenConditionTry(scenario, counters, condition)

        tryElement(
            context = context,
            elementTry = triedElement,
        )
    }

    override suspend fun tryAction(context: Context,  scenario: Scenario, action: Action) {
        val counters = scenarioRepository.getCounters(scenario.id.databaseId)

        tryElement(
            context = context,
            elementTry = ActionTry(scenario, counters, action),
        )
    }

    private fun tryElement(context: Context, elementTry: ScenarioTry) {
        Log.d(TAG, "Trying configured element")
        detectorEngine.startDetection(
            context = context,
            scenario = elementTry.scenario,
            rules = elementTry.rules,
            counters = elementTry.counters,
            conditionTest = elementTry is ScreenConditionTry,
            recordResults = false,
        )
    }

    @SuppressLint("WakelockTimeout")
    private fun updateWakeLockState(keepScreenOn: Boolean) {
        Log.i(TAG, "updateWakeLockState: keepScreenOn=$keepScreenOn")
        if (keepScreenOn) wakeLock.acquire()
        else wakeLock.release()
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        val contentPrefix = prefix.addDumpTabulationLvl()

        writer.apply {
            append(prefix).println("* SmartProcessingRepository:")

            append(contentPrefix)
                .append("- scenarioId=${scenarioId.value}; ")
                .append("canStartDetection=${canStartDetection.dumpWithTimeout() ?: false}; ")
                .append("detectionState=${detectionState.dumpWithTimeout() ?: DetectionState.INACTIVE}; ")
                .println()
        }
    }
}

private const val TAG = "SmartProcessingRepository"

/** The minimum detection quality for the algorithm. */
const val DETECTION_QUALITY_MIN = com.xm.zidonghua.core.detection.DETECTION_QUALITY_MIN
