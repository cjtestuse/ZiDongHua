package com.xm.zidonghua.feature.smart.config.domain

import android.content.Context
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.timing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** One draft workspace for every editor page. No analysis is performed on the start-button path. */
@OptIn(FlowPreview::class)
class TimingWorkspace internal constructor(
    private val repository: IRepository,
    private val readRoot: () -> TimingScene?,
    private val writeRoot: (TimingScene) -> Unit,
    private val newId: () -> Identifier,
    private val main: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val cloneGuard: ((Action, Identifier) -> Action)? = null,
) {
    data class Result(val snapshot: ConfigurationTimingSnapshot, val report: ConfigurationTimingReport,
        val ignored: Set<String>) {
        val pending get() = report.pending.filterNot { it.key in ignored }
    }
    enum class EditResult { APPLIED, STALE, INVALID }
    private data class Undo(val before: Map<Identifier, TimingScene>, val afterRevision: String)
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    private var scope: CoroutineScope? = null
    private var generation = 0L
    private val overrides = linkedMapOf<Identifier, TimingScene>()
    private val originals = linkedMapOf<Identifier, TimingScene>()
    private val loadedChildren = linkedMapOf<Identifier, TimingScene>()
    private var childrenEpoch = -1L
    private val decisions = linkedSetOf<String>()
    private var preferences: android.content.SharedPreferences? = null
    private val undo = ArrayDeque<Undo>()
    private val _result = MutableStateFlow<Result?>(null)
    val result: StateFlow<Result?> = _result.asStateFlow()
    private val _relatedChanged = MutableStateFlow(false)
    val relatedChanged: StateFlow<Boolean> = _relatedChanged.asStateFlow()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    fun decisionStore(context: Context) {
        if (preferences != null) return
        preferences = context.applicationContext.getSharedPreferences("timing_review", Context.MODE_PRIVATE)
        decisions.addAll(preferences?.getStringSet("continuous", emptySet()).orEmpty().toList().takeLast(512))
    }
    fun start(changeFlow: Flow<Unit>) {
        stop()
        scope = CoroutineScope(SupervisorJob() + main).also { session ->
            session.launch { changeFlow.collect { refresh() } }
            session.launch { changes.onStart { emit(Unit) }.debounce(100).collectLatest {
                val version = generation
                try {
                    val input = snapshot() ?: return@collectLatest
                    val report = withContext(worker) {
                        val job = currentCoroutineContext().job
                        ConfigurationTimingAnalyzer().analyze(input) { !job.isActive }
                    }
                    if (version != generation) return@collectLatest
                    TimingAnalysisCache.put(input, report, decisions)
                    _result.value = Result(input, report, decisions.toSet())
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    // A failed review is visible as incomplete, never as a successful empty result.
                    val root = readRoot() ?: return@collectLatest
                    val input = ConfigurationTimingSnapshot(root.scenario.id, mapOf(root.scenario.id to root))
                    val revision = withContext(worker) { input.revision }
                    _result.value = Result(input, ConfigurationTimingReport(revision, listOf(TimingFinding(
                        "review-unavailable", TimingPlace(root.scenario.id, root.rules.firstOrNull()?.id ?: root.scenario.id),
                        emptyList(), TimingReason.ANALYSIS_LIMIT, TimingLevel.CONFIGURATION)), false, 0), emptySet())
                    DiagnosticLog.record(DiagnosticEvent.TIMING_ANALYSIS_FAILED, failure = failure)
                }
            } }
        }
    }
    fun stop() {
        scope?.cancel(); scope = null; generation++
        overrides.clear(); originals.clear(); undo.clear(); loadedChildren.clear(); childrenEpoch = -1L
        _relatedChanged.value = false; _canUndo.value = false; _result.value = null
    }
    fun refresh() { generation++; changes.tryEmit(Unit) }
    private suspend fun snapshot(): ConfigurationTimingSnapshot? {
        repeat(3) {
            val version = generation
            val epoch = TimingAnalysisCache.epoch()
            if (childrenEpoch != epoch) { loadedChildren.clear(); childrenEpoch = epoch }
            val root = readRoot() ?: return null
            val children = loadedChildren + overrides
            val input = withContext(io) { TimingSnapshotLoader(repository).load(root, children) }
            if (epoch == TimingAnalysisCache.epoch() && version == generation) {
                loadedChildren.clear()
                input.scenes.filterKeys { it != root.scenario.id && it !in overrides }.entries.take(128)
                    .forEach { loadedChildren[it.key] = it.value }
                return input
            }
        }
        return null
    }
    suspend fun fresh(): Result? {
        repeat(3) {
            val version = generation
            val input = snapshot() ?: return null
            val started = System.nanoTime()
            val report = withContext(worker) { val job = currentCoroutineContext().job
                ConfigurationTimingAnalyzer().analyze(input) { !job.isActive } }
            // Restoring a temporary editor emits state changes too. Re-read rather than treating an
            // unchanged restored draft as stale; a real edit still fails the caller's revision check.
            if (version == generation) {
                DiagnosticLog.record(DiagnosticEvent.TIMING_ANALYZED, mapOf(
                    DiagnosticMetric.COUNT to report.pending.size.toLong(), DiagnosticMetric.TOTAL to report.visitedNodes.toLong(),
                    DiagnosticMetric.DURATION_MS to (System.nanoTime() - started) / 1_000_000,
                    DiagnosticMetric.FLAGS to if (report.complete) 1L else 0L))
                return Result(input, report, decisions.toSet())
            }
        }
        return null
    }

    suspend fun keepContinuous(revision: String, key: String): EditResult {
        val current = fresh() ?: return EditResult.STALE
        val finding = current.report.findings.firstOrNull { it.key == key } ?: return EditResult.STALE
        if (current.report.revision != revision) return EditResult.STALE
        if (finding.level == TimingLevel.CONFIGURATION || finding.reason == TimingReason.STALE_POSITION) return EditResult.INVALID
        decisions += key
        while (decisions.size > 512) decisions.remove(decisions.first())
        preferences?.edit()?.putStringSet("continuous", decisions.toSet())?.apply()
        refresh(); return EditResult.APPLIED
    }
    suspend fun reviewAgain(revision: String, key: String): EditResult {
        val current = fresh() ?: return EditResult.STALE
        if (current.report.revision != revision || current.report.findings.none { it.key == key }) return EditResult.STALE
        decisions.remove(key)
        preferences?.edit()?.putStringSet("continuous", decisions.toSet())?.apply()
        refresh(); return EditResult.APPLIED
    }
    /** All paths share one transaction in the draft; no partial insertion if any address is stale. */
    suspend fun apply(revision: String, key: String, guard: Action): EditResult {
        val current = fresh() ?: return EditResult.STALE
        if (current.report.revision != revision) return EditResult.STALE
        val finding = current.report.findings.firstOrNull { it.key == key } ?: return EditResult.STALE
        if (finding.insert == TimingInsert.NONE || !guard.isComplete() || guard !is Pause && guard !is WaitCondition) return EditResult.INVALID
        val locations = if (finding.insert == TimingInsert.AFTER_SOURCE) finding.sources else listOf(finding.target)
        if (locations.isEmpty()) return EditResult.INVALID
        val updated = current.snapshot.scenes.toMutableMap()
        for (place in locations.distinctBy { listOf(it.sceneId, it.ruleId, it.actionId, it.branch) }) {
            val scene = updated[place.sceneId] ?: return EditResult.STALE
            val id = newId()
            val item = cloneGuard?.invoke(guard, place.ruleId) ?: when (guard) {
                is Pause -> guard.copy(id = id, eventId = place.ruleId)
                is WaitCondition -> guard.copy(id = id, eventId = place.ruleId, conditionSet = guard.conditionSet.forEvent(place.ruleId))
                else -> return EditResult.INVALID
            }
            updated[place.sceneId] = scene.withTimingGuard(place, item, finding.insert == TimingInsert.AFTER_SOURCE) ?: return EditResult.STALE
        }
        val rootId = current.snapshot.root
        val changed = updated.filter { (id, scene) -> scene != current.snapshot.scenes[id] }
        changed.forEach { (id, _) -> if (id != rootId) originals.putIfAbsent(id, current.snapshot.scenes.getValue(id)) }
        changed.forEach { (id, scene) -> if (id == rootId) writeRoot(scene) else overrides[id] = scene }
        // Fingerprint exactly our write, not a later user edit made while a worker is running.
        val afterRevision = withContext(worker) { ConfigurationTimingSnapshot(rootId, updated).revision }
        undo.addLast(Undo(changed.keys.associateWith { current.snapshot.scenes.getValue(it) }, afterRevision))
        while (undo.size > 32) undo.removeFirst()
        _relatedChanged.value = overrides.isNotEmpty(); _canUndo.value = true
        DiagnosticLog.record(DiagnosticEvent.TIMING_EDITED, mapOf(DiagnosticMetric.KIND to if (guard is Pause) 1L else 2L,
            DiagnosticMetric.COUNT to locations.size.toLong()))
        refresh(); return EditResult.APPLIED
    }
    suspend fun undoLast(): EditResult {
        val entry = undo.lastOrNull() ?: return EditResult.INVALID
        val current = fresh() ?: return EditResult.STALE
        if (current.report.revision != entry.afterRevision) return EditResult.STALE
        entry.before.forEach { (id, scene) ->
            if (id == current.snapshot.root) writeRoot(scene)
            else if (scene == originals[id]) { overrides.remove(id); originals.remove(id) } else overrides[id] = scene
        }
        undo.removeLast(); _canUndo.value = undo.isNotEmpty(); _relatedChanged.value = overrides.isNotEmpty()
        refresh(); return EditResult.APPLIED
    }
    suspend fun saveRelated(root: TimingScene): Boolean {
        val saved = if (overrides.isEmpty()) repository.updateScenario(root.scenario, root.rules, root.counters)
            else repository.updateConfigurations(listOf(root) + overrides.values, originals.values.toList())
        if (!saved) return false
        // IDs of newly saved items are now final. Review the stored snapshot off Main and cache only a summary.
        try {
            val input = withContext(io) {
                repository.getScenario(root.scenario.id.databaseId)?.let { scene ->
                    TimingSnapshotLoader(repository).load(TimingScene(scene, repository.getRules(scene.id.databaseId), repository.getCounters(scene.id.databaseId)))
                }
            }
            if (input != null) {
                val report = withContext(worker) { val job = currentCoroutineContext().job
                    ConfigurationTimingAnalyzer().analyze(input) { !job.isActive } }
                TimingAnalysisCache.put(input, report, decisions)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { DiagnosticLog.record(DiagnosticEvent.TIMING_ANALYSIS_FAILED, failure = failure) }
        return true
    }
}
