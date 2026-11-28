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
package com.xm.zidonghua.core.processing.data

import com.xm.zidonghua.core.base.diagnostics.*

import android.content.Context
import android.graphics.Point
import android.content.Intent
import android.util.Log

import com.xm.zidonghua.core.detectionmodels.text.OCRModelsRepository
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRModel
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRModelState
import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.display.recorder.DisplayRecorder
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.detection.NativeDetector
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.ext.getAllOCRAlphabets
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.requiresScreenCapture
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.data.scaling.ScalingManager
import com.xm.zidonghua.core.settings.domain.SettingsRepository
import com.xm.zidonghua.core.processing.domain.SmartProcessingListener
import com.xm.zidonghua.core.processing.domain.RuleDebugSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import com.xm.zidonghua.core.processing.domain.model.ConditionTestResult
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

import com.xm.zidonghua.core.processing.data.processor.SceneActionExecutor
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.processing.data.processor.AutomationExecutionException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.system.measureNanoTime
import kotlin.time.Duration.Companion.milliseconds

/**
 * Detects [RuleEvent] conditions on a display and execute its actions.
 *
 * In order to detect, you must start recording the screen to get images to detect on, this can be done by calling
 * [startScreenRecord]. Or, you can start the detection of a list of [RuleEvent] by using [startDetection].
 * The states of the recording and the detection are available in [state].
 * Once you no longer needs to capture or detect, call [stopDetection] or [stopScreenRecord] to release all processing resources.
 */
@Singleton
class DetectorEngine @Inject constructor(
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    private val displayConfigManager: DisplayConfigManager,
    private val bitmapRepository: BitmapRepository,
    private val scalingManager: ScalingManager,
    private val displayRecorder: DisplayRecorder,
    private val actionExecutor: AndroidActionExecutor,
    private val settingsRepository: SettingsRepository,
    private val appComponentsProvider: AppComponentsProvider,
    private val ocrModelsRepository: OCRModelsRepository,
    private val sceneExecutor: SceneActionExecutor,
) {

    private val _conditionTestResults = MutableSharedFlow<ConditionTestResult?>(
        replay = 1, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    internal val conditionTestResults: SharedFlow<ConditionTestResult?> = _conditionTestResults

    /** Process the events conditions to detect them on the screen. */
    private var scenarioProcessor: ScenarioProcessor? = null
    private data class RunReportSession(val trace: com.xm.zidonghua.core.processing.domain.RunTrace,
        val store: com.xm.zidonghua.core.processing.domain.RecentRunStore,
        @Volatile var reason: DiagnosticReason = DiagnosticReason.USER_OR_CALLER_CANCELLED)
    @Volatile private var runReport: RunReportSession? = null
    /** Called only after the worker has stopped; no storage work runs in a menu click handler. */
    private fun finishRunReport() {
        val report = runReport ?: return
        runReport = null
        runCatching { report.store.put(report.trace.finish(report.reason)) }
            .onFailure { DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = it) }
    }
    private var ruleDebugSession: RuleDebugSession? = null
    private val debugOperationMutex = Mutex()
    private val _executionError = MutableStateFlow<DiagnosticReason?>(null)
    val executionError: StateFlow<DiagnosticReason?> = _executionError
    internal fun clearExecutionError() { _executionError.value = null }
    internal fun rejectStart(reason: DiagnosticReason) { _executionError.value = reason }
    private var callsScenes = false
    private val _screenCaptureStarted = MutableStateFlow(false)
    internal val screenCaptureStarted: StateFlow<Boolean> = _screenCaptureStarted
    private var captureActive: Boolean
        get() = _screenCaptureStarted.value
        set(value) { _screenCaptureStarted.value = value }
    private var needsScreenImages = false
    /** Detect the condition images on the screen image. */
    private var imageDetector: ImageDetector? = null

    /** Coroutine scope for the image processing. */
    private var processingScope: CoroutineScope? = null
    /** Cleanup must survive cancellation of the recording scope after a startup failure. */
    private val cleanupScope = CoroutineScope(ioDispatcher.limitedParallelism(1) + SupervisorJob())
    /** Coroutine job for the image currently processed. */
    private var processingJob: Job? = null
    private var debugCaptureFailureJob: Job? = null
    /** Coroutine job for the cleaning of the detection once stopped. */
    private var processingShutdownJob: Job? = null
    /** Startup is cancellable even before recording reaches RECORDING. */
    private var recordingStartJob: Job? = null
    /** One cleanup job shared by repeated full-stop requests. */
    private var recordingShutdownJob: Job? = null
    /** Coroutine job for the debounced orientation change handler. */
    private var orientationChangeJob: Job? = null

    /**
     * When true, [processScreenImages] will exit its loop after the current frame finishes rather
     * than being canceled mid-execution. Used by orientation-change handling so in-progress action
     * sequences are not interrupted.
     */
    @Volatile private var orientationChangeRequested: Boolean = false

    private val screenOrientationListener: (Context) -> Unit = { onScreenOrientationChanged() }

    /** Backing property for [state].*/
    private val _state = MutableStateFlow(DetectorState.CREATED)
    /** Current state of the detector. */
    internal val state: StateFlow<DetectorState> = _state

    /** Scenario currently processed. Null if not detecting. */
    private var minProcessingDurationNs: Long = DEFAULT_MIN_PROCESSING_DURATION_NS

    /**
     * Start the screen detection.
     *
     * This requires the media projection permission code and its data intent, they both can be retrieved using the
     * results of the activity intent provided by [MediaProjectionManager.createScreenCaptureIntent] (this Intent shows
     * the dialog warning about screen recording privacy). Any attempt to call this method without the correct screen
     * capture intent result will lead to a crash.
     *
     * Once started, you can use [startDetection]. Once you are done, call [stopScreenRecord].
     *
     * @param resultCode the result code provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param data the data intent provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param onRecordingStopped called when the screen recording is no longer running and a new request for media
     * projection should be done.
     */
    @Synchronized
    internal fun prepareWithoutScreenRecord() {
        if (_state.value != DetectorState.CREATED || recordingShutdownJob != null) return
        processingScope = CoroutineScope(ioDispatcher.limitedParallelism(1))
        _state.value = DetectorState.READY
    }

    @Synchronized
    internal fun startScreenRecord(
        resultCode: Int,
        data: Intent,
        onRecordingStopped: (() -> Unit)?,
    ) {
        if (_state.value !in setOf(DetectorState.CREATED, DetectorState.READY) || recordingShutdownJob != null) {
            Log.w(TAG, "startScreenRecord: Screen record is already started")
            return
        }

        val displaySize = displayConfigManager.displayConfig.sizePx
        if (displaySize.x <= 0 || displaySize.y <= 0) {
            Log.w(TAG, "startScreenRecord: Invalid display size $displaySize")
            return
        }

        _state.value = DetectorState.TRANSITIONING
        _executionError.value = null

        Log.i(TAG, "startScreenRecord")

        if (processingScope == null) processingScope = CoroutineScope(ioDispatcher.limitedParallelism(1))
        captureActive = true

        displayConfigManager.addOrientationListener(screenOrientationListener)

        recordingStartJob = processingScope?.launch(start = CoroutineStart.LAZY) {
            var recordingSize = Point(displayConfigManager.displayConfig.sizePx)
            displayRecorder.apply {
                startProjection(resultCode, data) {
                    Log.w(TAG, "projection lost")
                    DiagnosticLog.record(DiagnosticEvent.STOP_REQUESTED, mapOf(DiagnosticMetric.REASON to DiagnosticReason.PROJECTION_LOST.code))
                    this@DetectorEngine.stopScreenRecord()
                    onRecordingStopped?.invoke()
                }
                // Permission/service startup may finish after the phone has already rotated.
                recordingSize = Point(displayConfigManager.displayConfig.sizePx)
                startScreenRecord(recordingSize)
            }

            while (true) {
                val valid = displayRecorder.validateScreenCapture()
                currentCoroutineContext().ensureActive()
                val nextSize = synchronized(this@DetectorEngine) {
                    if (recordingShutdownJob != null) return@launch
                    val current = displayConfigManager.displayConfig.sizePx
                    if (current == recordingSize) {
                        _state.value = if (valid) DetectorState.RECORDING else DetectorState.ERROR_SCREEN_IMAGE_CAPTURE_FAILED
                        null
                    } else Point(current)
                } ?: break
                // A result from the old surface cannot validate the new orientation. Recheck after resizing;
                // a failure on an unchanged surface remains a failure, rather than being retried indefinitely.
                recordingSize = nextSize
                displayRecorder.resizeDisplay(nextSize)
            }
        }
        recordingStartJob?.start()
    }

    /**
     * Start the screen detection.
     *
     * After calling this method, all [Image] displayed on the screen will be checked for the provided clicks conditions
     * fulfillment. For each image, the first event in the list that is detected will be notified through the provided
     * callback.
     * [state] should be RECORDING to capture. Detection can be stopped with [stopDetection] or [stopScreenRecord].
     */
    @Synchronized
    internal fun startDetection(
        context: Context,
        scenario: Scenario,
        rules: List<RuleEvent>,
        counters: List<Counter>,
        conditionTest: Boolean = false,
        debugSession: RuleDebugSession? = null,
        recordResults: Boolean = true,
        imageDetectorFactory: () -> ImageDetector? = NativeDetector::newInstance,
    ) {
        // Debug editing can insert any action, including conditions requiring screen images.
        val captureRequired = debugSession != null || rules.requiresScreenCapture()
        if (_state.value !in setOf(DetectorState.RECORDING, DetectorState.READY) || recordingShutdownJob != null || (captureRequired && !captureActive)) {
            DiagnosticLog.begin(DiagnosticOperation.SCENARIO_RUN, sampled = false).finish(DiagnosticOutcome.REJECTED,
                if (captureRequired && !captureActive) DiagnosticReason.FRAME_UNAVAILABLE else DiagnosticReason.BUSY)
            Log.w(TAG, "startDetection: Screen record is not started.")
            debugSession?.fail("当前未准备好调试，请退出后重试")
            return
        }

        val detectorRequired = debugSession?.initialEvents?.any { event -> event.allConditions().any {
            it is com.xm.zidonghua.core.domain.model.condition.ScreenCondition }
        } ?: captureRequired
        runReport = if (recordResults && debugSession == null && !conditionTest && scenario.id.databaseId > 0)
            RunReportSession(com.xm.zidonghua.core.processing.domain.RunTrace(scenario.id.databaseId),
                com.xm.zidonghua.core.processing.domain.RecentRunStore(context)) else null
        _state.value = DetectorState.STARTING
        ruleDebugSession = debugSession
        needsScreenImages = captureRequired

        Log.i(TAG, "startDetection")
        DiagnosticLog.record(if (debugSession == null) DiagnosticEvent.RULE_STARTED else DiagnosticEvent.RULE_DEBUG_STARTED,
            mapOf(DiagnosticMetric.COUNT to rules.size.toLong()))
        _executionError.value = null
        callsScenes = rules.any { event -> event.allActions().any { it is RunScene } }

        debugCaptureFailureJob?.cancel()
        debugCaptureFailureJob = null
        if (debugSession != null) debugCaptureFailureJob = processingScope?.launch(ioDispatcher) {
            displayRecorder.captureFailure.collect { failure ->
                if (failure != null) {
                    DiagnosticLog.record(DiagnosticEvent.RULE_DEBUG_FAILED, failure = failure)
                    debugSession.fail("截屏读取失败")
                    stopScreenRecord()
                }
            }
        }

        processingScope?.launchProcessingJob {
            // Editing may have required capture earlier; a pure action run must release it.
            if (!captureRequired && captureActive) {
                orientationChangeJob?.cancelAndJoin()
                orientationChangeJob = null
                displayConfigManager.removeOrientationListener(screenOrientationListener)
                displayRecorder.stopProjection()
                captureActive = false
            }
            // Setup native detector
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            // Library loading can block on disk/linking. Never do it in the caller's UI thread.
            val detector = if (detectorRequired) DiagnosticLog.traceSync(DiagnosticOperation.NATIVE_PREPARE,
                mapOf(DiagnosticMetric.INDEX to 0L), sampled = false) { diagnostic ->
                imageDetectorFactory().also {
                    if (it == null) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.DETECTOR_UNAVAILABLE)
                }
            } else null
            imageDetector = detector
            // Cleanup joins this job before releasing the detector, including a cancelled factory call.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (detectorRequired && detector == null) {
                DiagnosticLog.completeCurrent(DiagnosticOutcome.REJECTED, DiagnosticReason.DETECTOR_UNAVAILABLE)
                runReport?.reason = DiagnosticReason.DETECTOR_UNAVAILABLE
                finishRunReport()
                _state.value = DetectorState.ERROR_NATIVE_DETECTOR_LIB_NOT_FOUND
                debugSession?.fail("无法加载图像检测组件")
                return@launchProcessingJob
            }
            detector?.let { DiagnosticLog.traceSync(DiagnosticOperation.NATIVE_PREPARE,
                mapOf(DiagnosticMetric.INDEX to 1L), sampled = false) { _ -> it.init() } }
            currentCoroutineContext().ensureActive()

            // Setup text detection models if needed
            val requiredAlphabets = (debugSession?.initialEvents ?: rules).getAllOCRAlphabets()
            if (requiredAlphabets.isNotEmpty()) {
                if (DiagnosticLog.trace(DiagnosticOperation.MODEL_LOAD, sampled = false) {
                    detector?.loadOcrModels(requiredAlphabets)
                } != true) {
                    DiagnosticLog.completeCurrent(DiagnosticOutcome.REJECTED, DiagnosticReason.MISSING_RESOURCE)
                    runReport?.reason = DiagnosticReason.MISSING_RESOURCE
                    finishRunReport()
                    _state.value = DetectorState.ERROR_OCR_MODEL_NOT_FOUND
                    debugSession?.fail("文字识别模型尚未安装，请先安装对应模型")
                    return@launchProcessingJob
                }
            }

            // Clear image cache and compute scaling info for detection
            currentCoroutineContext().ensureActive()
            bitmapRepository.clearCache()

            // Keep preview and execution on source pixels; quality only controls image preselection.
            if (captureRequired) displayRecorder.resizeDisplay(
                displaySize = scalingManager.startScaling(
                    quality = scenario.detectionQuality.toDouble(),
                    rules = rules,
                )
            )

            // Compute minimal processing duration
            val frameLimit = scenario.computeRate
            minProcessingDurationNs =
                if (frameLimit <= 0.0) DEFAULT_MIN_PROCESSING_DURATION_NS
                else (ONE_SECOND_IN_NANO / frameLimit).toLong()

            Log.i(TAG, "Process scenario at ${if (frameLimit == 0.0) "unlimited" else frameLimit} FPS " +
                    "(${minProcessingDurationNs}ns per loop)")

            _conditionTestResults.tryEmit(null)

            // Child scenes borrow this detector, frame source and input executor; no extra projection.
            val loadedAlphabets = requiredAlphabets.toMutableSet()
            sceneExecutor.configure(scenario.id.databaseId) { child, rules, childCounters ->
                val alphabets = rules.getAllOCRAlphabets()
                if (!loadedAlphabets.containsAll(alphabets)) {
                    if (detector?.loadOcrModels(loadedAlphabets + alphabets) != true)
                        throw AutomationExecutionException(DiagnosticReason.MISSING_RESOURCE, "调用场景所需的识别模型尚未安装")
                    loadedAlphabets += alphabets
                }
                var completed = false
                val processor = ScenarioProcessor(detector, scalingManager, child.randomize, rules, childCounters,
                    bitmapRepository::getImageConditionBitmap, actionExecutor,
                    onStopRequested = { completed = true }, progressListener = null, sceneExecutor = sceneExecutor,
                    frames = displayRecorder::acquireLatestBitmap,
                    executionCount = child.executionCount, isExecutionInfinite = child.isExecutionInfinite)
                processor.onScenarioStart(context)
                try {
                    val execute: suspend () -> Unit = {
                        while (!completed) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            val frame = if (rules.requiresScreenCapture()) displayRecorder.acquireLatestBitmap() else null
                            val executed = processor.process(frame)
                            if (!completed && !processor.processingState.areAllEventsDisabled()) {
                                if (rules.any { it.conditions.any { condition -> condition is com.xm.zidonghua.core.domain.model.condition.ScreenCondition } })
                                    delay(if (child.computeRate > 0) (1000.0 / child.computeRate).toLong().coerceAtLeast(16) else 50)
                                else if (!executed) processor.awaitChange()
                                else delay(if (child.computeRate > 0) (1000.0 / child.computeRate).toLong().coerceAtLeast(1) else 16)
                            }
                        }
                    }
                    if (child.isDurationInfinite) execute() else {
                        val finished = kotlinx.coroutines.withTimeoutOrNull(child.maxDurationMin * 60_000L) { execute(); true } == true
                        if (!finished) throw AutomationExecutionException(DiagnosticReason.DURATION_LIMIT, "调用场景已达到执行时间限制")
                    }
                    // A child scene's final navigation must settle before returning to
                    // its caller, whose next action may immediately touch the screen.
                    processor.awaitPendingNavigation()
                } finally { processor.onScenarioEnd() }
            }

            // Instantiate the processor and initialize its detection state.
            scenarioProcessor = ScenarioProcessor(

                imageDetector = detector,
                scalingManager = scalingManager,
                randomize = scenario.randomize,
                rules = rules,
                counters = counters,
                bitmapSupplier = bitmapRepository::getImageConditionBitmap,
                androidExecutor = actionExecutor,
                sceneExecutor = sceneExecutor,
                frames = displayRecorder::acquireLatestBitmap,
                unblockWorkaroundEnabled = settingsRepository.isInputBlockWorkaroundEnabled(),
                onStopRequested = { stopDetection(DiagnosticReason.ALL_RULES_COMPLETE) },
                progressListener = if (conditionTest) object : SmartProcessingListener {
                    private var startedAtNs = 0L
                    override fun onEventProcessingStarted(event: RuleEvent) { startedAtNs = System.nanoTime() }
                    override fun onEventProcessingCompleted(event: RuleEvent, fulfilled: Boolean, results: List<ProcessedConditionResult>) {
                        val result = results.filterIsInstance<ProcessedConditionResult.Screen>().firstOrNull() ?: return
                        val elapsedMs = ((System.nanoTime() - startedAtNs) / 1_000_000).coerceAtLeast(0)
                        _conditionTestResults.tryEmit(ConditionTestResult(result, elapsedMs))
                    }
                } else null,
                strictExecution = debugSession != null,
                runTrace = runReport?.trace,
                executionCount = scenario.executionCount, isExecutionInfinite = scenario.isExecutionInfinite,
            )
            scenarioProcessor?.onScenarioStart(context)

            if (debugSession != null) {
                _state.value = DetectorState.DETECTING
                debugSession.run(
                    checkConditions = {
                        debugOperationMutex.withLock {
                            // Let the confirmation touch finish before checking the target app.
                            delay(250)
                            val frame = if (debugSession.state.value.event.conditions.any {
                                it is com.xm.zidonghua.core.domain.model.condition.ScreenCondition
                            }) withTimeoutOrNull(2_000) {
                                var bitmap = displayRecorder.acquireLatestBitmap()
                                while (bitmap == null) {
                                    delay(20)
                                    bitmap = displayRecorder.acquireLatestBitmap()
                                }
                                bitmap
                            } else null
                            checkNotNull(scenarioProcessor).apply { updateDebugCounters(debugSession.counters) }
                                .checkDebugConditions(debugSession.state.value.event, frame,
                                    preserveIteration = debugSession.state.value.mode == com.xm.zidonghua.core.processing.domain.RuleDebugMode.SEQUENCE)
                        }
                    },
                    eligibility = { checkNotNull(scenarioProcessor).ruleSkipReason(it) },
                    onRuleCompleted = { checkNotNull(scenarioProcessor).completeDebugRule(it) },
                    onRoundBoundary = { checkNotNull(scenarioProcessor).endDebugRound() },
                    onSceneRoundCompleted = { checkNotNull(scenarioProcessor).let {
                        it.completeSceneRoundIfFinished(); it.canStartNextSceneRound
                    } },
                    startNextSceneRound = { check(checkNotNull(scenarioProcessor).startNextSceneRound()) },
                    launchNoticeProvider = { scenarioProcessor?.lastActivityLaunchNotice },
                    evaluateFlowConditions = { event, conditions, persistent ->
                        debugOperationMutex.withLock {
                            delay(250)
                            checkNotNull(scenarioProcessor).evaluateDebugFlowConditions(event, conditions, persistent)
                        }
                    },
                    execute = { event, action ->
                        debugOperationMutex.withLock {
                            delay(250)
                            checkNotNull(scenarioProcessor).apply { updateDebugCounters(debugSession.counters) }
                                .executeDebugAction(event, action)
                        }
                    },
                )
            } else if (needsScreenImages) processScreenImages() else processWithoutScreenImages()
        }
    }

    internal fun setInputBlockWorkaroundEnabled(enabled: Boolean) {
        scenarioProcessor?.setInputBlockWorkaroundEnabled(enabled)
    }

    /**
     * Called when the orientation of the screen changes.
     * As we now have different screen metrics, we need to stop and start the virtual display with the correct one.
     */
    @Synchronized
    private fun onScreenOrientationChanged() {
        if (recordingShutdownJob != null) return
        if (_state.value != DetectorState.DETECTING && _state.value != DetectorState.RECORDING) return

        Log.d(TAG, "onOrientationChanged")

        orientationChangeJob?.cancel()
        orientationChangeJob = processingScope?.launch {
            delay(ORIENTATION_CHANGE_DEBOUNCE_MS.milliseconds)

            if (ruleDebugSession != null) {
                val session = checkNotNull(ruleDebugSession)
                val interrupted = session.state.value.busy
                session.interruptStep()
                debugOperationMutex.withLock {
                    displayRecorder.resizeDisplay(scalingManager.refreshScaling())
                }
                if (interrupted) session.fail("屏幕方向已变化，本步已暂停，请检查后重新执行")
                return@launch
            }

            if (_state.value == DetectorState.DETECTING) {
                // Signal the loop to exit after the current frame so in-progress actions finish cleanly.
                orientationChangeRequested = true
                val completed = withTimeoutOrNull(2_000) { processingJob?.join(); true } == true
                if (!completed) {
                    // Never replay a partially executed rule after a rotation interrupted a long wait.
                    _state.value = DetectorState.TRANSITIONING
                    runReport?.reason = DiagnosticReason.DISPLAY_CHANGED
                    releaseDetectionResources()
                    displayRecorder.resizeDisplay(displayConfigManager.displayConfig.sizePx)
                    _state.value = if (captureActive) DetectorState.RECORDING else DetectorState.READY
                    _executionError.value = DiagnosticReason.DISPLAY_CHANGED
                    return@launch
                }
                orientationChangeRequested = false
                _conditionTestResults.tryEmit(null)
            }

            displayRecorder.resizeDisplay(
                displaySize = scalingManager.refreshScaling(),
            )

            if (_state.value == DetectorState.DETECTING) {
                processingScope?.launchProcessingJob {
                    if (needsScreenImages) processScreenImages() else processWithoutScreenImages()
                }
            }
        }
    }

    /**
     * Stop the screen detection started with [startDetection].
     *
     * After a call to this method, the events provided in the start method will no longer be checked on the current
     * image. Note that this will not stop the screen recording, you should still call [stopScreenRecord] to completely
     * release the [DetectorEngine] resources.
     */
    @Synchronized
    internal fun stopDetection(reason: DiagnosticReason = DiagnosticReason.USER_OR_CALLER_CANCELLED) {
        DiagnosticLog.record(DiagnosticEvent.STOP_REQUESTED, mapOf(DiagnosticMetric.RUN to (scenarioProcessor?.diagnosticRunId ?: 0L),
            DiagnosticMetric.OPERATION to DiagnosticOperation.SCENARIO_RUN.code, DiagnosticMetric.REASON to reason.code))
        if ((_state.value !in setOf(DetectorState.STARTING, DetectorState.DETECTING) && ruleDebugSession == null) || recordingShutdownJob != null) {
            Log.w(TAG, "stopDetection: detection is not started.")
            return
        }
        if (reason == DiagnosticReason.ALL_RULES_COMPLETE)
            DiagnosticLog.completeCurrent(DiagnosticOutcome.COMPLETED, reason)
        runReport?.reason = reason
        _state.value = DetectorState.TRANSITIONING
        ruleDebugSession?.stop()
        // Cancellation must reach a preparing worker now, not after it yields to queued cleanup.
        processingJob?.cancel()

        processingShutdownJob = processingScope?.launch(start = CoroutineStart.LAZY) {
            Log.i(TAG, "stopDetection")
            DiagnosticLog.record(DiagnosticEvent.RULE_STOPPED)

            orientationChangeJob?.cancelAndJoin()
            orientationChangeJob = null
            releaseDetectionResources()
            if (captureActive) displayRecorder.resizeDisplay(displayConfigManager.displayConfig.sizePx)

            _state.emit(if (captureActive) DetectorState.RECORDING else DetectorState.READY)
            processingShutdownJob = null
            minProcessingDurationNs  = DEFAULT_MIN_PROCESSING_DURATION_NS
        }
        processingShutdownJob?.start()
    }

    /**
     * Stop the screen recording and the detection, if any.
     *
     * Accepts requests during startup, detection shutdown and error states as well.
     * @return the job completing cleanup, or null if no recording resources exist.
     */
    @Synchronized
    internal fun stopScreenRecord(): Job? {
        recordingShutdownJob?.let { return it }
        val scope = processingScope ?: return null
        ruleDebugSession?.stop()
        Log.i(TAG, "stopScreenRecord")
        _state.value = DetectorState.TRANSITIONING
        recordingStartJob?.cancel()
        orientationChangeJob?.cancel()
        processingJob?.cancel()

        // Resource cleanup must also run if a failed startup has already cancelled the processing scope.
        val shutdown = cleanupScope.launch(start = CoroutineStart.LAZY) {
            try {
                recordingStartJob?.cancelAndJoin()
                orientationChangeJob?.cancelAndJoin()
                processingShutdownJob?.cancelAndJoin()
                if (processingJob != null || debugCaptureFailureJob != null || imageDetector != null || scenarioProcessor != null) {
                    releaseDetectionResources()
                }
            } finally {
                debugCaptureFailureJob?.cancelAndJoin()
                debugCaptureFailureJob = null
                try {
                    if (captureActive) displayConfigManager.removeOrientationListener(screenOrientationListener)
                } finally {
                    try {
                        if (captureActive) displayRecorder.stopProjection()
                    } finally {
                        scope.cancel()
                        synchronized(this@DetectorEngine) {
                            recordingStartJob = null
                            orientationChangeJob = null
                            processingShutdownJob = null
                            processingScope = null
                            captureActive = false
                            needsScreenImages = false
                            recordingShutdownJob = null
                            orientationChangeRequested = false
                            minProcessingDurationNs = DEFAULT_MIN_PROCESSING_DURATION_NS
                            _executionError.value = null
                            _state.value = DetectorState.CREATED
                        }
                    }
                }
            }
        }
        recordingShutdownJob = shutdown
        shutdown.start()
        return shutdown
    }

    private suspend fun releaseDetectionResources() {
        ruleDebugSession?.stop()
        ruleDebugSession = null
        // An execution failure is handled by the processing job itself; joining that job would deadlock.
        if (processingJob != currentCoroutineContext()[Job]) processingJob?.cancelAndJoin()
        processingJob = null
        finishRunReport()
        // ImageReader drains from frame callbacks while the shared projection remains open.
        // Keep its failure observer until the full screen-record session stops.
        try {
            imageDetector?.close()
        } finally {
            imageDetector = null
            try {
                scenarioProcessor?.onScenarioEnd()
            } finally {
                scenarioProcessor = null
            sceneExecutor.clear()
                try {
                    _conditionTestResults.tryEmit(null)
                } finally {
                    scalingManager.stopScaling()
                    orientationChangeRequested = false
                    minProcessingDurationNs = DEFAULT_MIN_PROCESSING_DURATION_NS
                }
            }
        }
    }

    private suspend fun processWithoutScreenImages() {
        _state.emit(DetectorState.DETECTING)
        while (processingJob?.isActive == true && !orientationChangeRequested) {
            val started = System.nanoTime()
            val processor = scenarioProcessor ?: break
            val executed = processor.process()
            if (!executed) processor.awaitChange()
            // Respect configured evaluation rate for action-only scenarios as well.
            val remaining = minProcessingDurationNs - (System.nanoTime() - started)
            if (executed || remaining > 0) delay(max(1L, remaining / ONE_MILLISECOND_IN_NANO))
        }
    }

    /** Process the latest images provided by the [DisplayRecorder]. */
    private suspend fun processScreenImages() {
        _state.emit(DetectorState.DETECTING)

        var processingDurationNs: Long
        while (processingJob?.isActive == true && !orientationChangeRequested) {
            val frameVersion = displayRecorder.frameVersion
            displayRecorder.acquireLatestFrame()?.let { frame ->
                var executed = false
                processingDurationNs = measureNanoTime {
                    executed = scenarioProcessor?.process(frame.bitmap, frame.sequence) == true
                }

                // Avoid looping infinitely to quickly for nothing.
                if (processingDurationNs < minProcessingDurationNs) {
                    delay(duration = max(
                        a = 1,
                        b = (minProcessingDurationNs - processingDurationNs) / ONE_MILLISECOND_IN_NANO,
                    ).milliseconds)
                }

                if (!executed) displayRecorder.awaitFrameAfter(frameVersion, NO_IMAGE_DELAY_MS)
            } ?: delay(NO_IMAGE_DELAY_MS.milliseconds)
        }
    }

    /**
     * Creates a new job executing the provided job automatically once the job is effectively created.
     * This allows to check the job state correctly within the [block], even quickly after its start, as the [launch]
     * method with the [CoroutineStart.DEFAULT] starts the coroutine execution before returning the resulting [Job].
     *
     * The job will be affected to the [processingJob] variable.
     *
     * @param block the coroutine code which will be invoked in the context of the provided scope.
     */
    private fun CoroutineScope.launchProcessingJob(block: suspend CoroutineScope.() -> Unit) {
        processingJob = launch(
            start = CoroutineStart.LAZY,
            block = {
                var inputSessionStarted = false
                var modelUsage: java.io.Closeable? = null
                try {
                    // Adjacent rules and child scenes borrow one input worker. Individual touch
                    // actions use nested sessions, so their completion must not kill the worker.
                    modelUsage = ocrModelsRepository.acquireModelUsage()
                    actionExecutor.beginTouchPlaybackSession()
                    inputSessionStarted = true
                    DiagnosticLog.trace(if (ruleDebugSession == null) DiagnosticOperation.SCENARIO_RUN else DiagnosticOperation.RULE_DEBUG, sampled = false) { block() }
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    DiagnosticLog.record(if (ruleDebugSession == null) DiagnosticEvent.SESSION_FAILED else DiagnosticEvent.RULE_DEBUG_FAILED, failure = failure)
                    val session = ruleDebugSession
                    if (session != null) {
                        session.fail(failure.message ?: "调试初始化失败")
                        Log.e(TAG, "Rule debugging failed: ${failure.javaClass.simpleName}")
                    } else {
                        // A rejected launch must stop later gestures without crashing the app or its scope.
                        _state.value = DetectorState.TRANSITIONING
                        runReport?.reason = (failure as? DiagnosticFailure)?.diagnosticReason ?: DiagnosticReason.EXCEPTION
                        releaseDetectionResources()
                        if (captureActive) displayRecorder.resizeDisplay(displayConfigManager.displayConfig.sizePx)
                        _state.value = if (captureActive) DetectorState.RECORDING else DetectorState.READY
                        _executionError.value = (failure as? DiagnosticFailure)?.diagnosticReason ?: DiagnosticReason.EXCEPTION
                    }
                } finally {
                    try {
                        if (inputSessionStarted) withContext(NonCancellable) { actionExecutor.endTouchPlaybackSession() }
                    } finally { modelUsage?.close() }
                }
            },
        )
        processingJob?.start()
    }

    private suspend fun ImageDetector.loadOcrModels(required: Set<OCRAlphabet>): Boolean {
        val ocrDetectModelPath = ocrModelsRepository.getDetectionModel()?.getOCRModelPath()
        val ocrRecoModels = ocrModelsRepository.getTextConditionsRecognitionModels(required)
        if (ocrDetectModelPath.isNullOrEmpty() || ocrRecoModels.size != required.size) {
            Log.e(TAG, "Can't start detection, OCR models config is invalid")
            return false
        }

        return loadTextDetectionModels(ocrDetectModelPath, ocrRecoModels)
    }
}

private fun OCRModel.getOCRModelPath(): String? =
    (state as? OCRModelState.Installed)?.path

private suspend fun OCRModelsRepository.getTextConditionsRecognitionModels(required: Set<OCRAlphabet>): Map<String, String> =
    buildMap {
        required.forEach { alphabet ->
            val modelPath = getRecognitionModelPath(alphabet) ?: return@forEach
            put(alphabet.name, modelPath)
        }
    }


/** The different states of the [DetectorEngine]. */
internal enum class DetectorState {
    /** The engine is created and ready to be used. */
    CREATED,
    /** Configured without screen capture. */
    READY,
    /** A run has reserved the engine and is preparing resources on the processing dispatcher. */
    STARTING,
    /**
     * The engine is transitioning between two states.
     * During this state, new starts are ignored; full-stop requests still release resources.
     */
    TRANSITIONING,
    /** The screen is being recorded. */
    RECORDING,
    /** The screen is being recorded and the detection is running. */
    DETECTING,
    /** The native lib can't be loaded and the detection can't be used. */
    ERROR_NATIVE_DETECTOR_LIB_NOT_FOUND,
    /** The text detection models required for this scenario are not found. */
    ERROR_OCR_MODEL_NOT_FOUND,
    /** The device's GPU driver can't expose screen capture buffers for CPU access. */
    ERROR_SCREEN_IMAGE_CAPTURE_FAILED,
}

/**
 * Waiting delay after getting a null image.
 * This is to avoid spamming when there is no image.
 */
private const val NO_IMAGE_DELAY_MS = 20L
/** Debounce delay for orientation changes, to avoid restarting detection on every intermediate rotation event. */
private const val ORIENTATION_CHANGE_DEBOUNCE_MS = 100L

/** The value of 1 second in nanoseconds. */
private const val ONE_SECOND_IN_NANO = 1000000000L
/** The value of 1 milliseconds  in nanoseconds.*/
private const val ONE_MILLISECOND_IN_NANO = 1000000L
/** The default minimal processing duration in nanoseconds. */
private const val DEFAULT_MIN_PROCESSING_DURATION_NS = ONE_MILLISECOND_IN_NANO

/** Tag for logs. */
private const val TAG = "DetectorEngine"
