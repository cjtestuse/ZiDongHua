package com.xm.zidonghua.core.processing.domain

import android.content.Context
import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import org.json.JSONArray
import org.json.JSONObject

/** Deliberately contains no names, coordinates, recognized text, package names, screenshots or input values. */
data class RunEntry(val ruleId: Long, val actionId: Long?, val reason: DiagnosticReason, val completed: Boolean)
data class RecentRun(val sceneId: Long, val startedAt: Long, val endedAt: Long, val reason: DiagnosticReason,
    val ruleExecutions: Long, val entries: List<RunEntry>, val completedSceneRounds: Long = 0)

/** The hot path only updates bounded memory; storage happens once after resource cleanup. */
internal class RunTrace(private val sceneId: Long, private val startedAt: Long = System.currentTimeMillis()) {
    private val entries = java.util.ArrayDeque<RunEntry>()
    private val gates = linkedMapOf<Long, DiagnosticReason>()
    private var completedRules = 0L
    private var completedRounds = 0L
    @Synchronized fun sceneRoundCompleted() { if (completedRounds < Long.MAX_VALUE) completedRounds++ }
    @Synchronized fun gate(rule: RuleEvent, reason: DiagnosticReason) {
        if (gates.size == 100 && rule.getValidId() !in gates) gates.remove(gates.keys.first())
        gates[rule.getValidId()] = reason
    }
    @Synchronized fun ruleCompleted(rule: RuleEvent) {
        if (completedRules < Long.MAX_VALUE) completedRules++
        gates.remove(rule.getValidId())
    }
    @Synchronized fun action(rule: RuleEvent, action: Action, reason: DiagnosticReason = DiagnosticReason.NONE, completed: Boolean = true) {
        if (entries.size == 50) entries.removeFirst()
        entries.addLast(RunEntry(action.eventId.databaseId.takeIf { it > 0 } ?: rule.getValidId(), action.getValidId(), reason, completed))
    }
    @Synchronized fun finish(reason: DiagnosticReason, endedAt: Long = System.currentTimeMillis()): RecentRun {
        val waiting = gates.filterValues { it != DiagnosticReason.NONE && it != DiagnosticReason.LIMIT_REACHED }
            .entries.take(20).map { RunEntry(it.key, null, it.value, false) }
        return RecentRun(sceneId, startedAt, endedAt, reason, completedRules, entries.toList() + waiting, completedRounds)
    }
}

/** One recent result per scene, at most 10 scenes / 70 rows per scene, private app storage. */
class RecentRunStore(context: Context) {
    private val appContext = context.applicationContext
    private val preferences get() = appContext.getSharedPreferences("recent_run_results", Context.MODE_PRIVATE)
    fun get(sceneId: Long): RecentRun? = synchronized(lock) { read().firstOrNull { it.sceneId == sceneId } }
    fun put(run: RecentRun) = synchronized(lock) {
        val list = (listOf(run.copy(entries = run.entries.takeLast(70))) + read().filterNot { it.sceneId == run.sceneId }).take(10)
        preferences.edit().putString("results", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()).apply()
    }
    fun remove(sceneId: Long) = synchronized(lock) {
        preferences.edit().putString("results",JSONArray().apply { read().filterNot { it.sceneId == sceneId }.forEach {put(it.toJson())} }.toString()).apply()
    }
    private fun read(): List<RecentRun> = try {
        val array = JSONArray(preferences.getString("results", "[]"))
        (0 until minOf(array.length(), 10)).mapNotNull { index -> runCatching { array.getJSONObject(index).toRun() }.getOrNull() }
    } catch (_: Exception) { emptyList() }
    private fun RecentRun.toJson() = JSONObject().put("scene", sceneId).put("start", startedAt).put("end", endedAt)
        .put("reason", reason.name).put("rules", ruleExecutions).put("rounds", completedSceneRounds).put("entries", JSONArray().apply {
            entries.forEach { put(JSONObject().put("rule",it.ruleId).put("action",it.actionId ?: -1).put("reason",it.reason.name).put("completed",it.completed)) }
        })
    private fun JSONObject.toRun(): RecentRun {
        val rows = getJSONArray("entries")
        return RecentRun(getLong("scene"),getLong("start"),getLong("end"),DiagnosticReason.valueOf(getString("reason")),getLong("rules"),
            (0 until minOf(rows.length(),70)).map { index -> rows.getJSONObject(index).let {
                RunEntry(it.getLong("rule"),it.getLong("action").takeIf { id -> id >= 0 },DiagnosticReason.valueOf(it.getString("reason")),it.getBoolean("completed")) } }, optLong("rounds", 0))
    }
    private companion object { val lock = Any() }
}
