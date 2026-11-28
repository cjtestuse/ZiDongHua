package com.xm.zidonghua.core.common.permissions.model

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric

/** Observe only our component. Missing system APIs remain unknown, not a reported revocation. */
data class AccessibilityServiceState(
    val connected: Boolean,
    val systemEnabled: Boolean?,
    val listedInSettings: Boolean?,
    val enabledByManager: Boolean?,
) {
    val isGranted: Boolean get() = connected || enabledByManager == true ||
        (systemEnabled == true && listedInSettings == true)

    fun record(phase: AccessibilityStatePhase) {
        val values = listOf(connected, systemEnabled, listedInSettings, enabledByManager)
        DiagnosticLog.record(DiagnosticEvent.ACCESSIBILITY_STATE, mapOf(
            DiagnosticMetric.PHASE to phase.ordinal.toLong(),
            DiagnosticMetric.FLAGS to values.foldIndexed(0L) { index, mask, value ->
                if (value == true) mask or (1L shl index) else mask
            },
            DiagnosticMetric.CONFIG_FLAGS to values.foldIndexed(0L) { index, mask, value ->
                if (value != null) mask or (1L shl index) else mask
            },
        ))
    }

    companion object {
        fun read(context: Context, component: ComponentName, connected: Boolean): AccessibilityServiceState =
            AccessibilityServiceState(
                connected = connected,
                systemEnabled = runCatching {
                    Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
                }.getOrNull(),
                listedInSettings = runCatching {
                    Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                        ?.split(':')?.any { ComponentName.unflattenFromString(it) == component } ?: false
                }.getOrNull(),
                enabledByManager = runCatching {
                    context.getSystemService(AccessibilityManager::class.java)
                        ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                        ?.any { ComponentName.unflattenFromString(it.id) == component }
                }.getOrNull(),
            )
    }
}

/** Stable diagnostic phases; append new phases rather than changing existing ordinals. */
enum class AccessibilityStatePhase { PERMISSION_CHECK, APP_RESUMED, SYSTEM_CONNECTED, READY, UNBOUND, DESTROYED, TASK_REMOVED }
