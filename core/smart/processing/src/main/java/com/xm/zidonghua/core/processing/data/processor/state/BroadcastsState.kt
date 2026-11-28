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

import com.xm.zidonghua.core.domain.ext.allConditions
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

import com.xm.zidonghua.core.base.SafeBroadcastReceiver
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent


interface IBroadcastsState {
    fun isBroadcastReceived(condition: TriggerCondition.OnBroadcastReceived): Boolean
}

internal class BroadcastsState(
    triggerEvents: List<RuleEvent>,
): IBroadcastsState {

    var onBroadcastReceived: () -> Unit = {}

    private val knownActions = triggerEvents.flatMap { it.allConditions() }
        .filterIsInstance<TriggerCondition.OnBroadcastReceived>().map { it.intentAction }.toSet()
    private val lock = Any()
    private val pendingActions = mutableSetOf<String>()
    private var iterationActions: Set<String> = emptySet()

    private val broadcastFilter: IntentFilter = IntentFilter().apply {
        knownActions.forEach(::addAction)
    }

    private val broadcastReceiver = object : SafeBroadcastReceiver(broadcastFilter) {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.action?.let { intentAction ->
                synchronized(lock) { pendingActions.add(intentAction) }
                onBroadcastReceived()
            }
        }
    }

    fun onProcessingStarted(context: Context) {
        if (knownActions.isEmpty()) return
        broadcastReceiver.register(context)
    }

    fun onProcessingStopped() {
        if (knownActions.isEmpty()) return
        broadcastReceiver.unregister()
        synchronized(lock) { pendingActions.clear(); iterationActions = emptySet() }
    }

    override fun isBroadcastReceived(condition: TriggerCondition.OnBroadcastReceived): Boolean =
        condition.intentAction in iterationActions

    fun beginIteration() = synchronized(lock) {
        iterationActions = pendingActions.toSet()
        pendingActions.clear()
    }

    /** A debug round can remain paused for minutes; include signals received since its last check. */
    fun refreshDebugIteration() = synchronized(lock) {
        iterationActions = iterationActions + pendingActions
        pendingActions.clear()
    }

    fun resetForSceneRound() = synchronized(lock) {
        pendingActions.clear(); iterationActions = emptySet()
    }

    fun clearReceivedBroadcast() {
        iterationActions = emptySet()
    }
}
