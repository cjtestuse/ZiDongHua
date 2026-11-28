package com.xm.zidonghua.diagnostics

import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.common.actions.ActivityLaunchStatus
import com.xm.zidonghua.core.common.actions.ActivityLaunchFailure
import com.xm.zidonghua.recording.shizuku.*
import org.json.JSONArray
import org.json.JSONObject

/** Ship the exact numeric vocabulary with every archive, rather than relying on a separately maintained list. */
internal fun diagnosticCatalog(): JSONObject = JSONObject().apply {
    put("schemaVersion", 1)
    fun table(values: List<Pair<Long, String>>) = JSONArray(values.map { (code, name) -> JSONObject().put("code", code).put("name", name) })
    put("operations", table(DiagnosticOperation.entries.map { it.code to it.name }))
    put("kinds", table(DiagnosticKind.entries.map { it.code to it.name }))
    put("outcomes", table(DiagnosticOutcome.entries.map { it.code to it.name }))
    put("reasons", table(DiagnosticReason.entries.map { it.code to it.name }))
    put("phases", table(DiagnosticPhase.entries.map { it.code to it.name }))
    put("activityLaunchStatuses", table(ActivityLaunchStatus.entries.map { it.code to it.name }))
    put("activityLaunchFailures", table(ActivityLaunchFailure.entries.map { it.code to it.name }))
    put("launchChannels", table(listOf(1L to "LAUNCHER_APPS", 2L to "ACCESSIBILITY_START_ACTIVITY")))
    put("shizukuErrors", table(RecordingInputFailure.entries.mapIndexed { code, value -> code.toLong() to value.name }))
    put("shizukuStatuses", table(ShizukuRecordingStatus.entries.mapIndexed { code, value -> code.toLong() to value.name }))
    put("selfTestStages", table(SelfTestStage.entries.mapIndexed { code, value -> code.toLong() to value.name }))
    put("selfTestFailures", table(SelfTestFailure.entries.mapIndexed { code, value -> code.toLong() to value.name }))
    put("events", JSONArray(DiagnosticEvent.entries.map { it.name }))
    put("metrics", JSONArray(DiagnosticMetric.entries.map { it.name }))
    put("codeOwners", table(DiagnosticLog.codeOwners().map { it.key to it.value }))
}
