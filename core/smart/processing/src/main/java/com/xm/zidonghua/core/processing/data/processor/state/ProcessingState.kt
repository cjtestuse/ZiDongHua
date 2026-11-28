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
package com.xm.zidonghua.core.processing.data.processor.state

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.xm.zidonghua.core.base.SafeBroadcastReceiver
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent

internal interface ConditionState : IBroadcastsState, ICountersState, ITimersState

internal class ProcessingState(
    rules: List<RuleEvent>,
    counters: List<Counter>,
    private val eventsState: EventsState = EventsState(rules),
    private val broadcastsState: BroadcastsState = BroadcastsState(rules),
    private val countersState: CountersState = CountersState(counters),
    private val timersState: TimersState = TimersState(rules),
    private val cooldownState: CooldownsState = CooldownsState(),
    private val clock: () -> Long = System::currentTimeMillis,
) : ConditionState, IBroadcastsState by broadcastsState, ICountersState by countersState, ITimersState by timersState,
    IEventsState by eventsState, ICooldownsState by cooldownState {

    override fun getRules(): List<RuleEvent> = eventsState.getRules()

    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val clockChanged = AtomicBoolean(false)
    private val calendarClockReceiver = object : SafeBroadcastReceiver(IntentFilter().apply {
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_TIMEZONE_CHANGED)
        addAction(Intent.ACTION_SCREEN_ON)
    }) {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_TIME_CHANGED || intent?.action == Intent.ACTION_TIMEZONE_CHANGED)
                clockChanged.set(true)
            changes.trySend(Unit)
        }
    }

    init {
        broadcastsState.onBroadcastReceived = { changes.trySend(Unit) }

        eventsState.setEventStateListener(object : EventStateListener {
            override fun onEventEnabled(event: RuleEvent): Unit = this@ProcessingState.onEventEnabled(event)
            override fun onEventDisabled(event: RuleEvent): Unit = this@ProcessingState.onEventDisabled(event)
        })
    }

    fun onProcessingStarted(context: Context) {
        broadcastsState.onProcessingStarted(context)
        timersState.onProcessingStarted()
        if (timersState.hasCalendarTimers) calendarClockReceiver.register(context, exported = false)
    }

    fun onProcessingStopped() {
        broadcastsState.onProcessingStopped()
        if (timersState.hasCalendarTimers) calendarClockReceiver.unregister()
        clockChanged.set(false)
        timersState.onProcessingStopped()
    }

    fun resetForSceneRound() {
        broadcastsState.resetForSceneRound()
        timersState.resetForSceneRound()
        eventsState.resetForSceneRound()
        while (changes.tryReceive().isSuccess) { }
    }

    fun beginIteration() {
        // Drain before the snapshot: a broadcast arriving afterwards remains pending and wakes us.
        while (changes.tryReceive().isSuccess) { }
        if (clockChanged.getAndSet(false)) timersState.onClockChanged()
        broadcastsState.beginIteration()
        timersState.beginIteration()
    }

    fun refreshDebugIteration() {
        if (clockChanged.getAndSet(false)) timersState.onClockChanged()
        broadcastsState.refreshDebugIteration()
        timersState.beginIteration()
    }

    suspend fun awaitChange() {
        val now = clock()
        val deadline = listOfNotNull(timersState.nextDeadlineDelay(now), cooldownState.nextDeadlineDelay(now)).minOrNull()
        if (deadline == null) changes.receive()
        // Calendar plans are woken by time, timezone and screen-on broadcasts rather than
        // checking a potentially hours-away deadline every second.
        else withTimeoutOrNull(if (timersState.hasCalendarTimers) deadline else deadline.coerceAtMost(1000L)) { changes.receive() }
    }

    fun clearIterationState() {
        broadcastsState.clearReceivedBroadcast()
    }

    private fun onEventEnabled(event: RuleEvent) {
        event.sharedTimerConditions().forEach { condition ->
            if (condition is TriggerCondition.OnTimerReached) timersState.setTimerStartToNow(condition)
        }

    }

    private fun onEventDisabled(event: RuleEvent) {
        event.sharedTimerConditions().forEach { condition ->
            if (condition is TriggerCondition.OnTimerReached) timersState.setTimerToDisabled(condition.getValidId())
        }

        cooldownState.removeCooldown(event)
    }
}
