package com.xm.zidonghua.feature.smart.config.ui.common.starters

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.common.overlays.menu.implementation.ActivityStarterOverlayMenu
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ScreenCaptureGateEntryPoint {
    fun smartProcessingRepository(): SmartProcessingRepository
}

/** A permission continuation belongs to the starter overlay and is removed on every dismissal path. */
internal object ScreenCaptureRequests {
    const val EXTRA_REQUEST = "screen_capture_request"
    private val granted = ConcurrentHashMap<String, Boolean>()
    fun create(): String = UUID.randomUUID().toString().also { granted[it] = false }
    fun grant(id: String?) { if (id != null) granted.replace(id, true) }
    fun consume(id: String): Boolean = granted.remove(id) == true
}

internal fun BaseOverlay.withScreenCapture(required: Boolean = true, onCancelled: () -> Unit = {}, action: () -> Unit) {
    if (!required) { action(); return }
    lifecycleScope.launch {
        val repository = EntryPoints.get(context.applicationContext, ScreenCaptureGateEntryPoint::class.java).smartProcessingRepository()
        if (repository.isScreenCaptureStarted.first()) { action(); return@launch }
        val owner = this@withScreenCapture
        val request = ScreenCaptureRequests.create()
        overlayManager.navigateTo(context, object : ActivityStarterOverlayMenu(
            RestartMediaProjectionActivity.getStartIntent(context).putExtra(ScreenCaptureRequests.EXTRA_REQUEST, request),
        ) {
            override fun onDestroy() {
                super.onDestroy()
                owner.runAfterCaptureReturn(if (ScreenCaptureRequests.consume(request)) action else onCancelled)
            }
        }, hideCurrent = true)
    }
}

/** Called while the starter is being popped, so a destination can queue before the parent resumes. */
internal fun LifecycleOwner.runAfterCaptureReturn(action: () -> Unit) {
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) action()
}
