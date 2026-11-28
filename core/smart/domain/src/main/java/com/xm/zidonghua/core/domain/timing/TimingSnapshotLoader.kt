package com.xm.zidonghua.core.domain.timing

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.base.timing.ExecutionTiming
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.model.action.RunScene
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Callers run this on IO; one load per reachable scene, including calls in branches. */
class TimingSnapshotLoader(private val repository: IRepository) {
    suspend fun load(root: TimingScene, overrides: Map<Identifier, TimingScene> = emptyMap()): ConfigurationTimingSnapshot {
        val scenes = linkedMapOf(root.scenario.id to root.frozen())
        val queue = java.util.ArrayDeque<Pair<Identifier, Int>>()
        fun calls(scene: TimingScene, depth: Int) {
            scene.rules.flatMap { it.allActions() }.filterIsInstance<RunScene>().forEach {
                it.targetScenarioId?.let { id -> queue.addLast(id to depth) }
            }
        }
        calls(root, 1)
        val visited = mutableSetOf(root.scenario.id)
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (id, depth) = queue.removeFirst()
            if (!visited.add(id) || depth >= ExecutionTiming.MAX_SCENE_CALL_DEPTH) continue
            val scene = overrides[id] ?: repository.getScenario(id.databaseId)?.let {
                TimingScene(it, repository.getRules(id.databaseId), repository.getCounters(id.databaseId))
            } ?: continue
            scenes[id] = scene.frozen()
            calls(scene, depth + 1)
        }
        return ConfigurationTimingSnapshot(root.scenario.id, scenes)
    }
}

/** No configuration content or geometry is retained after editing; startup reads only this bounded summary. */
object TimingAnalysisCache {
    data class Entry(val revision: String, val pending: Int, val complete: Boolean, val dependencies: Set<Identifier>)
    private val values = linkedMapOf<Identifier, Entry>()
    private var configurationEpoch = 0L
    @Synchronized fun epoch(): Long = configurationEpoch
    @Synchronized fun put(snapshot: ConfigurationTimingSnapshot, report: ConfigurationTimingReport, ignored: Set<String> = emptySet()) {
        values.remove(snapshot.root)
        values[snapshot.root] = Entry(report.revision, report.pending.count { it.key !in ignored }, report.complete, snapshot.scenes.keys.toSet())
        while (values.size > 8) values.remove(values.keys.first())
    }
    @Synchronized fun get(id: Identifier) = values[id]
    @Synchronized fun invalidate(id: Identifier) { configurationEpoch++; values.entries.removeAll { id in it.value.dependencies } }
    @Synchronized fun clear() { configurationEpoch++; values.clear() }
}
