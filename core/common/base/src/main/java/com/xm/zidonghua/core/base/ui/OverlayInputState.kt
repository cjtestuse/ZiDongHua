package com.xm.zidonghua.core.base.ui

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Observe only window IDs and input geometry. No nodes, titles, text or screenshots are read. */
@Singleton
class OverlayInputState @Inject constructor(@Dispatcher(IO) private val io: CoroutineDispatcher) {
    @Volatile private var service: WeakReference<AccessibilityService>? = null
    private val changes = MutableStateFlow(0L)
    private val waiters = AtomicInteger()

    fun attach(value: AccessibilityService) {
        service = WeakReference(value)
        value.serviceInfo?.let { info ->
            info.eventTypes = info.eventTypes or AccessibilityEvent.TYPE_WINDOWS_CHANGED
            value.serviceInfo = info
        }
        changes.value++
    }

    fun detach(value: AccessibilityService) {
        if (service?.get() === value) { service = null; changes.value++ }
    }

    fun onWindowsChanged() { if (waiters.get() > 0) changes.value++ }

    suspend fun awaitRegion(windowId: Int, expected: Region, hiddenWindowId: Int? = null): Boolean {
        if (windowId < 0) return false
        val connection = service?.get() ?: return false
        waiters.incrementAndGet()
        try {
            return withTimeoutOrNull(2_000) {
                while (service?.get() === connection) {
                    val revision = changes.value
                    val matches = withContext(io) {
                        // A previous transition may still be present in AccessibilityInteractionClient's cache.
                        // Invalidate it only at this bounded presentation boundary, never during execution.
                        val windows = try {
                            if (Build.VERSION.SDK_INT >= 33) connection.clearCache()
                            connection.windows
                        } catch (_: RuntimeException) { return@withContext false }
                        try {
                            val activeMatches = windows.any { window ->
                                if (window.id != windowId) false
                                else {
                                    val actual = Region()
                                    if (Build.VERSION.SDK_INT >= 33) window.getRegionInScreen(actual)
                                    else { val bounds = Rect(); window.getBoundsInScreen(bounds); actual.set(bounds) }
                                    actual == expected
                                }
                            }
                            activeMatches && windows.none { window ->
                                window.id == hiddenWindowId && !Rect().also(window::getBoundsInScreen).isEmpty
                            }
                        } catch (_: RuntimeException) { false }
                        finally { windows.forEach { it.recycle() } }
                    }
                    if (service?.get() !== connection) return@withTimeoutOrNull false
                    if (matches) return@withTimeoutOrNull true
                    changes.first { it > revision }
                }
                false
            } ?: false
        } finally { waiters.decrementAndGet() }
    }
}
