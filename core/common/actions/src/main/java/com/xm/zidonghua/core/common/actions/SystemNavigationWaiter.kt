package com.xm.zidonghua.core.common.actions

import kotlinx.coroutines.delay

/** Wait only after navigation, without a permanent observer or reading any window content. */
internal class SystemNavigationWaiter(
    private val now: () -> Long,
    private val windows: () -> List<NavigationWindow>?,
) {
    suspend fun await(): NavigationWaitResult {
        val started = now()
        var changed = started
        var previous = windows()
        while (true) {
            delay(50)
            val current = windows()
            val time = now()
            if (current != previous) { changed = time; previous = current }
            val elapsed = time - started
            // A navigation request returns before its animation. An unchanged window ID alone
            // does not mean it has finished; require a minimum transition and a quiet interval.
            if (elapsed >= 600 && current?.isNotEmpty() == true && time - changed >= 250)
                return NavigationWaitResult.STABLE
            if (elapsed >= 800 && current == null) return NavigationWaitResult.UNAVAILABLE
            if (elapsed >= 2_500) return NavigationWaitResult.TIMEOUT
        }
    }
}

internal data class NavigationWindow(val id: Int, val active: Boolean, val focused: Boolean,
    val left: Int, val top: Int, val right: Int, val bottom: Int)
internal enum class NavigationWaitResult { STABLE, UNAVAILABLE, TIMEOUT }
