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

import com.xm.zidonghua.core.domain.model.event.RuleEvent

interface IEventsState {
    fun isEventEnabled(eventId: Long): Boolean
    fun areAllEventsDisabled(): Boolean
    fun getRules(): List<RuleEvent>
    fun enableAll()
    fun enableEvent(eventId: Long)
    fun disableAll()
    fun disableEvent(eventId: Long)
    fun toggleAll()
    fun toggleEvent(eventId: Long)
    fun setEventStateListener(listener: EventStateListener)
}

interface EventStateListener {
    fun onEventEnabled(event: RuleEvent)
    fun onEventDisabled(event: RuleEvent)
}

/** One ordered rule set and its enabled subset, shared by every condition type. */
internal class EventsState(events: List<RuleEvent>) : IEventsState {

    /** Set of enabled events ids. */
    private val enabledEventsMap: MutableMap<Long, RuleEvent> = mutableMapOf()
    /** Map of the all events. */
    private val eventsMap: Map<Long, RuleEvent> = buildMap {
        events.forEach { event ->
            if (event.enabledOnStart) enabledEventsMap[event.getValidId()] = event
            put(event.getValidId(), event)
        }
    }

    private var eventEnabledListener: EventStateListener? = null
    // The run's rule definitions never mutate. Enabled state is maintained separately.
    private val orderedRules = eventsMap.values.sortedBy { it.priority }

    override fun setEventStateListener(listener: EventStateListener) { eventEnabledListener = listener }

    override fun isEventEnabled(eventDbId: Long): Boolean =
        enabledEventsMap.containsKey(eventDbId)

    override fun areAllEventsDisabled(): Boolean =
        enabledEventsMap.isEmpty()

    override fun getRules(): List<RuleEvent> = orderedRules

    override fun enableEvent(eventId: Long) {
        if (enabledEventsMap.containsKey(eventId)) return
        val event = eventsMap[eventId] ?: return

        enabledEventsMap[eventId] = event
        eventEnabledListener?.onEventEnabled(event)
    }

    override fun disableEvent(eventId: Long) {
        if (!enabledEventsMap.containsKey(eventId)) return
        val event = eventsMap[eventId] ?: return

        enabledEventsMap.remove(eventId)
        eventEnabledListener?.onEventDisabled(event)
    }

    override fun toggleEvent(eventId: Long) {
        if (enabledEventsMap.containsKey(eventId)) disableEvent(eventId)
        else enableEvent(eventId)
    }

    fun resetForSceneRound() {
        disableAll()
        orderedRules.filter { it.enabledOnStart }.forEach { enableEvent(it.getValidId()) }
    }

    override fun enableAll() {
        eventsMap.keys.forEach(::enableEvent)
    }

    override fun disableAll() {
        eventsMap.keys.forEach(::disableEvent)
    }

    override fun toggleAll() {
        eventsMap.keys.forEach(::toggleEvent)
    }
}
