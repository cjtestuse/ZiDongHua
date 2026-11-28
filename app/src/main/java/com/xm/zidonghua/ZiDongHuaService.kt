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
package com.xm.zidonghua

import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.content.Intent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent

import com.xm.zidonghua.core.base.Dumpable
import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.base.extensions.requestFilterKeyEvents
import com.xm.zidonghua.core.base.extensions.startForegroundMediaProjectionServiceCompat
import com.xm.zidonghua.core.base.notifications.NotificationIds
import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.xm.zidonghua.core.common.permissions.model.AccessibilityServiceState
import com.xm.zidonghua.core.common.permissions.model.AccessibilityStatePhase
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.common.quality.domain.QualityMetricsMonitor
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.core.settings.domain.SettingsRepository
import com.xm.zidonghua.feature.qstile.domain.QSTileActionHandler
import com.xm.zidonghua.feature.qstile.domain.QSTileRepository
import com.xm.zidonghua.localservice.LocalService

import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import dagger.hilt.android.AndroidEntryPoint
import java.io.FileDescriptor
import java.io.PrintWriter
import javax.inject.Inject

/**
 * AccessibilityService implementation for the ZiDongHua.
 *
 * Started automatically by Android once the user has defined this service has an accessibility service, it provides
 * an API to start and stop the DetectorEngine correctly in order to display the overlay UI and record the screen for
 * clicks detection.
 * This API is offered through the [LocalService] class, which is instantiated in the
 * [LocalAccessibilityServiceConnection] object. This system is used instead of the usual binder interface because
 * an [AccessibilityService] already has its own binder, and it can't be changed. To access this local service,
 * use [LocalAccessibilityServiceConnection].
 *
 * We need this service to be an accessibility service in order to inject the detected event on the currently
 * displayed activity. This injection is made by the [dispatchGesture] method, which is called everytime an event has
 * been detected.
 */
@AndroidEntryPoint
class ZiDongHuaService : AccessibilityService() {

    @Inject lateinit var localServiceConnectionProvider: dagger.Lazy<LocalAccessibilityServiceConnection>
    private val localServiceConnection get() = localServiceConnectionProvider.get()
    @Inject lateinit var overlayManagerProvider: dagger.Lazy<OverlayManager>
    private val overlayManager get() = overlayManagerProvider.get()
    @Inject lateinit var displayConfigManagerProvider: dagger.Lazy<DisplayConfigManager>
    private val displayConfigManager get() = displayConfigManagerProvider.get()
    @Inject lateinit var smartProcessingRepositoryProvider: dagger.Lazy<SmartProcessingRepository>
    private val smartProcessingRepository get() = smartProcessingRepositoryProvider.get()
    @Inject lateinit var bitmapManagerProvider: dagger.Lazy<BitmapRepository>
    private val bitmapManager get() = bitmapManagerProvider.get()
    @Inject lateinit var qualityMetricsMonitorProvider: dagger.Lazy<QualityMetricsMonitor>
    private val qualityMetricsMonitor get() = qualityMetricsMonitorProvider.get()
    @Inject lateinit var settingsRepositoryProvider: dagger.Lazy<SettingsRepository>
    private val settingsRepository get() = settingsRepositoryProvider.get()
    @Inject lateinit var tileRepositoryProvider: dagger.Lazy<QSTileRepository>
    private val tileRepository get() = tileRepositoryProvider.get()
    @Inject lateinit var appComponentsProviderProvider: dagger.Lazy<AppComponentsProvider>
    private val appComponentsProvider get() = appComponentsProviderProvider.get()
    @Inject lateinit var actionExecutorProvider: dagger.Lazy<AndroidActionExecutor>
    private val actionExecutor get() = actionExecutorProvider.get()
    @Inject lateinit var overlayInputStateProvider: dagger.Lazy<com.xm.zidonghua.core.base.ui.OverlayInputState>
    @Inject lateinit var recordingInputProvider: dagger.Lazy<com.xm.zidonghua.recording.domain.RecordingInput>
    private val recordingInput get() = recordingInputProvider.get()
    @Inject lateinit var shizukuRecordingProvider: dagger.Lazy<com.xm.zidonghua.recording.shizuku.ShizukuRecordingController>
    private val shizukuRecording get() = shizukuRecordingProvider.get()

    private val startupScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private var startupJob: kotlinx.coroutines.Job? = null
    private var connected = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        recordAccessibilityState(AccessibilityStatePhase.SYSTEM_CONNECTED)
        startupJob?.cancel()
        startupJob = startupScope.launch {
            com.xm.zidonghua.recovery.StartupReadiness.prepare(applicationContext)
            com.xm.zidonghua.recovery.StartupReadiness.ready.collect { ready ->
                if (ready && !connected) {
                    connected = true
                    connectReadyService()
                }
            }
        }
    }

    private fun connectReadyService() {
        DiagnosticLog.record(DiagnosticEvent.SERVICE_CONNECTED)
        overlayInputStateProvider.get().attach(this)

        qualityMetricsMonitor.onServiceConnected()
        actionExecutor.init(this)
        recordingInput.attach(this)
        actionExecutor.setTouchGestureInjector(shizukuRecording)

        tileRepository.setTileActionHandler(
            object : QSTileActionHandler {
                override fun isRunning(): Boolean = localServiceConnection.isServiceStarted()

                override fun startSmartScenario(resultCode: Int, data: Intent?, scenario: Scenario) {
                    localServiceConnection.getLocalService()?.startSmartScenario(resultCode, data, scenario)
                }
                override fun stop() {
                    localServiceConnection.getLocalService()?.stopScenario()
                }
            }
        )

        localServiceConnection.onAccessibilityServiceStarted(
            LocalService(
                context = this,
                overlayManager = overlayManager,
                appComponentsProvider = appComponentsProvider,
                smartProcessingRepository = smartProcessingRepository,
                settingsRepository = settingsRepository,
                dismissNotificationShade = {
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                        performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                },
                onStart = ::onLocalServiceStarted,
                onStop = ::onLocalServiceStopped,
                onCaptureRequested = { notification ->
                    startForegroundMediaProjectionServiceCompat(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID, notification)
                },
            )
        )
        recordAccessibilityState(AccessibilityStatePhase.READY)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        recordAccessibilityState(AccessibilityStatePhase.UNBOUND)
        startupJob?.cancel()
        if (!connected) return super.onUnbind(intent)
        connected = false
        overlayInputStateProvider.get().detach(this)
        DiagnosticLog.record(DiagnosticEvent.SERVICE_DISCONNECTED)
        shizukuRecording.releaseRecording()
        recordingInput.detach()
        localServiceConnection.getLocalService()?.apply {
            stopScenario()
            release()
        }
        localServiceConnection.onAccessibilityServiceStopped()

        qualityMetricsMonitor.onServiceUnbind()
        actionExecutor.clear()
        return super.onUnbind(intent)
    }

    private fun onLocalServiceStarted(scenarioId: Long, serviceNotification: Notification?) {
        qualityMetricsMonitor.onServiceForegroundStart()

        serviceNotification?.let {
            startForegroundMediaProjectionServiceCompat(NotificationIds.FOREGROUND_SERVICE_NOTIFICATION_ID, it)
        }
        requestFilterKeyEvents(true)

        displayConfigManager.startMonitoring(this)
        tileRepository.setTileScenario(scenarioId = scenarioId)
    }

    private fun onLocalServiceStopped() {
        qualityMetricsMonitor.onServiceForegroundEnd()
        actionExecutor.resetState()

        requestFilterKeyEvents(false)
        stopForeground(STOP_FOREGROUND_REMOVE)

        displayConfigManager.stopMonitoring()
        bitmapManager.clearCache()
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean =
        (localServiceConnection.getLocalService() as? LocalService)?.onKeyEvent(event) ?: super.onKeyEvent(event)

    override fun onMotionEvent(event: MotionEvent) {
        if (connected) recordingInput.onMotionEvent(event)
    }

    override fun onDestroy() {
        recordAccessibilityState(AccessibilityStatePhase.DESTROYED)
        startupScope.cancel()
        if (connected) {
            overlayInputStateProvider.get().detach(this)
            shizukuRecording.releaseRecording()
            recordingInput.detach()
        }
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        recordAccessibilityState(AccessibilityStatePhase.TASK_REMOVED)
        super.onTaskRemoved(rootIntent)
    }

    private fun recordAccessibilityState(phase: AccessibilityStatePhase) {
        AccessibilityServiceState.read(this, android.content.ComponentName(this, ZiDongHuaService::class.java),
            connected).record(phase)
    }

    /**
     * Dump the state of the service via adb.
     * adb shell "dumpsys activity service com.xm.zidonghua"
     */
    override fun dump(fd: FileDescriptor?, writer: PrintWriter?, args: Array<out String>?) {
        if (writer == null) return
        // Diagnostics must not instantiate repositories while startup is blocked by damaged data.
        if (!connected) { writer.println("* ZiDongHuaService: awaiting successful startup validation"); return }

        writer.append("* ZiDongHuaService:").println()
        writer.append(Dumpable.DUMP_DISPLAY_TAB)
            .append("- isStarted=").append("${localServiceConnection.isServiceStarted()}; ")
            .println()

        displayConfigManager.dump(writer)
        bitmapManager.dump(writer)
        overlayManager.dump(writer)
        smartProcessingRepository.dump(writer)
        actionExecutor.dump(writer)
        qualityMetricsMonitor.dump(writer)

    }

    override fun onInterrupt() { /* Unused */ }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (connected && event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
            overlayInputStateProvider.get().onWindowsChanged()
    }
}

/** Tag for the logs. */
private const val TAG = "ZiDongHuaService"
