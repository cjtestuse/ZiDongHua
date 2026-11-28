/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.recording.domain

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

/** Owns touchscreen capture only while the recorder is in the foreground, never during replay. */
@Singleton
class RecordingInput @Inject constructor() {
    private var service = WeakReference<AccessibilityService>(null)
    private var owner: Any? = null
    private var listener: ((MotionEvent) -> Unit)? = null
    private var previousSources: Int? = null
    val isCapturing: Boolean get() = owner != null

    fun attach(accessibilityService: AccessibilityService) {
        detach()
        service = WeakReference(accessibilityService)
    }

    fun detach() {
        owner?.let(::stop)
        service.clear()
    }

    fun start(recordingOwner: Any, onMotionEvent: (MotionEvent) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val accessibilityService = service.get() ?: return false
        val info = accessibilityService.serviceInfo ?: return false
        if (owner != null && owner !== recordingOwner) return false
        if (previousSources == null) previousSources = info.motionEventSources
        owner = recordingOwner
        listener = onMotionEvent
        info.motionEventSources = previousSources!! or InputDevice.SOURCE_TOUCHSCREEN
        accessibilityService.serviceInfo = info
        return true
    }

    fun stop(recordingOwner: Any) {
        if (owner !== recordingOwner) return
        listener = null
        owner = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) restoreSources()
        previousSources = null
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun restoreSources() {
        val accessibilityService = service.get() ?: return
        val info = accessibilityService.serviceInfo ?: return
        info.motionEventSources = previousSources ?: 0
        accessibilityService.serviceInfo = info
    }

    fun onMotionEvent(event: MotionEvent) {
        if (event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) listener?.invoke(event)
    }
}
