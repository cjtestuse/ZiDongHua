package com.xm.zidonghua.core.common.actions

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import com.xm.zidonghua.core.base.diagnostics.*

/** Use the system's launcher entry API for an ordinary app icon, preserving custom intents verbatim. */
internal class ActivityLauncher(
    private val context: Context,
    private val launcherApps: () -> LauncherApps? = { context.getSystemService(LauncherApps::class.java) },
) {
    fun start(intent: Intent, request: ActivityLaunchRequest, service: AccessibilityService) {
        val ordinaryIcon = request.advanced == false && intent.component != null &&
            intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            (intent.extras?.isEmpty != false)
        if (ordinaryIcon) {
            val launcher = runCatching { launcherApps() }.getOrNull()
            if (launcher != null) {
                record(request, channel = 1)
                try {
                    launcher.startMainActivity(checkNotNull(intent.component), Process.myUserHandle(), intent.sourceBounds, null)
                    return
                } catch (failure: Exception) {
                    // Older/vendor services may not implement the launcher route. The regular route
                    // retains the same caller permissions and still reports an explicit rejection.
                    record(request, channel = 1, reason = when (failure) {
                        is SecurityException -> 3
                        is android.content.ActivityNotFoundException -> 2
                        else -> 6
                    })
                }
            }
        }
        record(request, channel = 2)
        service.startActivity(intent)
    }

    private fun record(request: ActivityLaunchRequest, channel: Long, reason: Long = 0) =
        DiagnosticLog.record(DiagnosticEvent.LAUNCH_DISPATCH_ATTEMPT,
            request.metrics() + mapOf(DiagnosticMetric.CHANNEL to channel, DiagnosticMetric.REASON to reason))
}
