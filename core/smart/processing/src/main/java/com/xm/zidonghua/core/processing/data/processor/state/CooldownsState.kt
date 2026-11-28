/*
 * Copyright (C) 2026 Kevin Buzeau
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

interface ICooldownsState {

    fun startCooldownIfNeeded(screenEvent: RuleEvent)
    fun removeCooldown(screenEvent: RuleEvent)
    fun isCooldownRunning(screenEvent: RuleEvent): Boolean
}

internal class CooldownsState(private val clock: () -> Long = System::currentTimeMillis) : ICooldownsState {

    /** Map of screen event ids to their cooldown end timestamps in ms. */
    private val activeCooldowns: MutableMap<Long, Long> = mutableMapOf()

    fun nextDeadlineDelay(nowMs: Long): Long? = activeCooldowns.values.asSequence()
        .filter { it > nowMs && it != Long.MAX_VALUE }.map { it - nowMs }.minOrNull()

    override fun startCooldownIfNeeded(screenEvent: RuleEvent) {
        if (screenEvent.cooldownMs <= 0) return
        val now = clock()
        activeCooldowns[screenEvent.getValidId()] = if (Long.MAX_VALUE - now < screenEvent.cooldownMs)
            Long.MAX_VALUE else now + screenEvent.cooldownMs
    }

    override fun removeCooldown(screenEvent: RuleEvent) {
        activeCooldowns.remove(screenEvent.getValidId())
    }

    override fun isCooldownRunning(screenEvent: RuleEvent): Boolean {
        val activeCooldownEnd = activeCooldowns[screenEvent.getValidId()] ?: return false // No cooldown found

        if (clock() < activeCooldownEnd) return true // Cooldown is running

        activeCooldowns.remove(screenEvent.getValidId())
        return false // Cooldown has ended
    }

}
