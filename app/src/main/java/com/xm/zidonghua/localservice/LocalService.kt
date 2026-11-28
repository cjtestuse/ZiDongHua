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
package com.xm.zidonghua.localservice

import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent
import com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.view.KeyEvent

import com.xm.zidonghua.core.base.data.AppComponentsProvider
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityService
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.core.processing.domain.model.DetectionState
import com.xm.zidonghua.core.settings.domain.SettingsRepository
import com.xm.zidonghua.feature.smart.config.ui.mainmenu.MainMenu
import com.xm.zidonghua.feature.notifications.ServiceNotificationController
import com.xm.zidonghua.feature.notifications.ServiceNotificationListener

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class LocalService(
    private val context: Context,
    private val overlayManager: OverlayManager,
    private val appComponentsProvider: AppComponentsProvider,
    private val settingsRepository: SettingsRepository,
    private val smartProcessingRepository: SmartProcessingRepository,
    private val dismissNotificationShade: () -> Boolean,
    private val onStart: (scenarioId: Long, foregroundNotification: Notification?) -> Unit,
    private val onStop: () -> Unit,
    private val onCaptureRequested: (Notification) -> Unit = {},
) : LocalAccessibilityService {

    /** Scope for this LocalService. */
    private val serviceScope: CoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var smartScenarioName: String = ""

    /** Coroutine job for the delayed start of engine & ui. */
    private var startJob: Job? = null
    /** Pending detection startup must not outlive the loaded scenario. */
    private var detectionStartJob: Job? = null
    /** Wait for the notification panel to close before dispatching the first action. */
    private var notificationStartJob: Job? = null
    /** Cleanup stays alive when the accessibility service unbinds. */
    private var cleanupJob: Job? = null
    private var isReleased: Boolean = false

    /** Controls the notifications for the foreground service. */
    private val notificationController: ServiceNotificationController by lazy {
        ServiceNotificationController(
            context = context,
            appComponentsProvider = appComponentsProvider,
            listener = object : ServiceNotificationListener {
                override fun onPlay() = play()
                override fun onPause()= pause()
                override fun onShow() = showMenu()
                override fun onHide() = hideMenu()
                override fun onStop() = stopScenario()
            }
        )
    }

    /** State of this LocalService. */
    private var state: LocalServiceState = LocalServiceState(isStarted = false, isSmartLoaded = false)
    /** True if the overlay is started, false if not. */
    internal val isStarted: Boolean
        get() = state.isStarted

    init {
        settingsRepository.isInputBlockWorkaroundEnabledFlow.onEach { enabled ->
            smartProcessingRepository.setInputBlockWorkaroundEnabled(enabled)
        }.launchIn(serviceScope)

        smartProcessingRepository.detectionState.map { it == DetectionState.STARTING || it == DetectionState.DETECTING }.distinctUntilChanged().onEach { isRunning ->
            // Notification/SystemUI work must follow the controls' actual presentation.
            // The acknowledgement is cached by the menu, not another draw or timed delay.
            if ((!isRunning || smartProcessingRepository.awaitStartPresentation()) &&
                smartProcessingRepository.isRunning() == isRunning)
                notificationController.updateNotification(context, isRunning, !overlayManager.isOverlayStackHidden())
        }.launchIn(serviceScope)

        overlayManager.isStackHidden
            .onEach { isStackHidden ->
                notificationController.updateNotification(
                    context,
                    smartProcessingRepository.isRunning(),
                    !isStackHidden
                )
            }
            .launchIn(serviceScope)
    }

    /**
     * Start the overlay UI and instantiates the detection objects.
     *
     * This requires the media projection permission code and its data intent, they both can be retrieved using the
     * results of the activity intent provided by [MediaProjectionManager.createScreenCaptureIntent] (this Intent
     * shows the dialog warning about screen recording privacy). Any attempt to call this method without the
     * correct screen capture intent result will lead to a crash.
     *
     * @param resultCode the result code provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param data the data intent provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param scenario the identifier of the scenario of clicks to be used for detection.
     */
    override fun startSmartScenario(resultCode: Int, data: Intent?, scenario: Scenario, openConfiguration: Boolean) {
        if (isStarted || cleanupJob != null || isReleased) return
        state = LocalServiceState(isStarted = true, isSmartLoaded = true)
        DiagnosticLog.record(DiagnosticEvent.SESSION_STARTED, mapOf(DiagnosticMetric.MODE to 0L))
        smartScenarioName = scenario.name

        onStart(
            scenario.id.databaseId,
            notificationController.createNotification(
                context = context,
                scenarioName = scenario.name,
                isRunning = false,
                isMenuVisible = true
            ).takeIf { data != null }
        )

        startJob = serviceScope.launch {
            val mainMenu = MainMenu(openConfigurationOnStart = openConfiguration) { stopScenario() }

            smartProcessingRepository.apply {
                setScenarioId(scenario.id, markAsUsed = true)
                setProjectionErrorHandler { mainMenu.onMediaProjectionLost() }
            }

            overlayManager.navigateTo(
                context = context,
                newOverlay = mainMenu,
            )

            if (data == null) smartProcessingRepository.prepareWithoutScreenRecord()
            else smartProcessingRepository.startScreenRecord(resultCode, data)
        }
    }

    override fun startSmartScreenRecord(resultCode: Int, data: Intent) {
        if (!isStarted || !state.isSmartLoaded || isReleased) return
        serviceScope.launch {
            onCaptureRequested(notificationController.createNotification(context, smartScenarioName, false, true))
            smartProcessingRepository.startScreenRecord(resultCode, data)
        }
    }

    override fun stopScenario() {
        if (!isStarted) return
        DiagnosticLog.record(DiagnosticEvent.SESSION_STOPPED)
        state = LocalServiceState(isStarted = false, isSmartLoaded = false)

        startJob?.cancel()
        notificationStartJob?.cancel()
        detectionStartJob?.cancel()

        cleanupJob = serviceScope.launch(start = CoroutineStart.LAZY) {
            try {
                try {
                    startJob?.join()
                    startJob = null
                    notificationStartJob?.join()
                    notificationStartJob = null
                    detectionStartJob?.join()
                    detectionStartJob = null
                } finally {
                    try {
                        overlayManager.closeAll(context)
                    } finally {
                        smartProcessingRepository.stopScreenRecord()?.join()
                    }
                }
            } finally {
                try {
                    onStop()
                } finally {
                    try {
                        notificationController.destroyNotification()
                    } finally {
                        cleanupJob = null
                        if (isReleased) {
                            notificationController.release()
                            serviceScope.cancel()
                        }
                    }
                }
            }
        }
        cleanupJob?.start()
    }

    override suspend fun stopScenarioAndAwait() {
        stopScenario()
        cleanupJob?.join()
    }

    override fun release() {
        if (isReleased) return
        isReleased = true
        stopScenario()
        if (cleanupJob == null) {
            notificationController.release()
            serviceScope.cancel()
        }
    }

    internal fun onKeyEvent(event: KeyEvent?): Boolean {
        event ?: return false
        return overlayManager.propagateKeyEvent(event)
    }

    private fun play() {
        if (!isStarted || isReleased || notificationStartJob?.isActive == true) return
        notificationStartJob = serviceScope.launch {
            if (dismissNotificationShade()) delay(1_000)
            if (!isStarted || isReleased) return@launch
            if (state.isSmartLoaded && !smartProcessingRepository.isRunning()) {
                startSmartScenario()

            }
        }
    }

    private fun pause() {
        notificationStartJob?.cancel()
        serviceScope.launch {
            if (!isStarted || isReleased) return@launch
            when {
                smartProcessingRepository.isRunning() -> smartProcessingRepository.stopDetection()
            }
        }
    }

    private fun startSmartScenario() {
        if (!isStarted || isReleased || detectionStartJob?.isActive == true) return
        detectionStartJob = serviceScope.launch {
            if (!isStarted || isReleased) return@launch
            smartProcessingRepository.startDetection(
                context = context,
            )
        }
    }

    private fun hideMenu() {
        if (!isStarted || isReleased) return
        overlayManager.hideAll()
    }

    private fun showMenu() {
        if (!isStarted || isReleased) return
        overlayManager.restoreVisibility()
    }
}

private data class LocalServiceState(
    val isStarted: Boolean,
    val isSmartLoaded: Boolean,
)
