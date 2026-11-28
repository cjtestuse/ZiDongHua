/*
 * Copyright (C) 2023 Kevin Buzeau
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
package com.xm.zidonghua.core.common.actions.sequence

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log

import com.xm.zidonghua.core.base.workarounds.UnblockGestureScheduler
import com.xm.zidonghua.core.base.workarounds.buildUnblockGesture
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.common.actions.gesture.buildSingleStroke
import com.xm.zidonghua.core.common.actions.gesture.line
import com.xm.zidonghua.core.common.actions.gesture.moveTo
import com.xm.zidonghua.core.common.actions.utils.getPauseDurationMs
import com.xm.zidonghua.core.common.actions.sequence.GestureAction
import com.xm.zidonghua.core.common.actions.sequence.Repeatable

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

@Singleton
class GestureActionExecutor @Inject constructor(
    private val androidExecutor: AndroidActionExecutor,
) {

    private val randomSource: Random = Random(System.currentTimeMillis())
    @Volatile private var unblockGestureScheduler: UnblockGestureScheduler? = null



    suspend fun onScenarioLoopFinished() {
        if (unblockGestureScheduler?.shouldTrigger() == true) {
            withContext(Dispatchers.Main) {
                Log.i(TAG, "Injecting unblock gesture")
                androidExecutor.dispatchGesture(
                    GestureDescription.Builder().buildUnblockGesture()
                )
            }
        }
    }

    suspend fun execute(action: GestureAction, randomize: Boolean, requireGestureSuccess: Boolean = false) {
        val random = if (randomize) randomSource else null
        when (action) {
            is GestureAction.Click -> executeClick(action, random, requireGestureSuccess)
            is GestureAction.Swipe -> executeSwipe(action, random, requireGestureSuccess)
            is GestureAction.Pause -> executePause(action, random)
        }
    }

    private suspend fun executeClick(click: GestureAction.Click, random: Random?, requireGestureSuccess: Boolean) {
        val clickGesture = GestureDescription.Builder().buildSingleStroke(
            path = Path().apply { moveTo(click.position, random) },
            durationMs = click.pressDurationMs,
            random = random,
        )

        executeRepeatableGesture(clickGesture, click, requireGestureSuccess)
    }

    private suspend fun executeSwipe(swipe: GestureAction.Swipe, random: Random?, requireGestureSuccess: Boolean) {
        val swipeGesture = GestureDescription.Builder().buildSingleStroke(
            path = Path().apply {
                line(
                    from = swipe.fromPosition,
                    to = swipe.toPosition,
                    random = random,
                )
            },
            durationMs = swipe.swipeDurationMs,
            random = random,
        )

        executeRepeatableGesture(swipeGesture, swipe, requireGestureSuccess)
    }

    private suspend fun executePause(pause: GestureAction.Pause, random: Random?) {
        delay(pause.pauseDurationMs.getPauseDurationMs(random))
    }

    private suspend fun executeRepeatableGesture(gesture: GestureDescription, repeatable: Repeatable, requireGestureSuccess: Boolean) {
        repeatable.repeat {
            withContext(Dispatchers.Main) {
                if (requireGestureSuccess) check(androidExecutor.dispatchGestureWithResult(gesture)) { "Gesture injection failed" }
                else androidExecutor.dispatchGesture(gesture)
            }
            onScenarioLoopFinished()
        }
    }
}

private const val TAG = "GestureActionExecutor"
