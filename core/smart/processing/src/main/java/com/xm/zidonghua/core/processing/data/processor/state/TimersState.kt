package com.xm.zidonghua.core.processing.data.processor.state

import com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.schedule.CronSchedule
import java.util.TimeZone

interface ITimersState {
    fun getTimerDue(conditionId: Long): Boolean? = null
    fun getTimerEndMs(conditionId: Long): Long?
    fun setTimerStartToNow(condition: TriggerCondition.OnTimerReached)
    fun setTimerToDisabled(conditionId: Long)
    fun consumeScheduledTimer(condition: TriggerCondition.OnTimerReached, occurrenceMs: Long?) = Unit
}

internal class TimersState(
    private val triggerEvents: List<RuleEvent>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeZone: () -> TimeZone = TimeZone::getDefault,
) : ITimersState {
    private val timers = triggerEvents.flatMap { it.sharedTimerConditions() }.filterIsInstance<TriggerCondition.OnTimerReached>()
    val hasCalendarTimers = timers.any { it.isScheduled }
    private val iterationDue = mutableMapOf<Long, Boolean>()
    private val idToTimerEnd = mutableMapOf<Long, Long>()
    private val lastConsumed = mutableMapOf<Long, Long>()
    private val armedAt = mutableMapOf<Long, Long>()
    private var zone = timeZone()

    fun onProcessingStarted() {
        onProcessingStopped()
        zone = timeZone()
        val now = clock()
        triggerEvents.filter { it.enabledOnStart }.flatMap { it.sharedTimerConditions() }
            .filterIsInstance<TriggerCondition.OnTimerReached>().forEach { arm(it, now) }
    }

    /** Keep consumed calendar occurrences across scene rounds. Relative timers are armed by rule enablement. */
    fun resetForSceneRound() {
        iterationDue.clear(); idToTimerEnd.clear(); armedAt.clear(); zone = timeZone()
    }

    fun onClockChanged() {
        zone = timeZone()
        val now = clock()
        timers.filter { it.isScheduled && idToTimerEnd.containsKey(it.getValidId()) }.forEach { arm(it, now) }
        iterationDue.clear()
    }

    fun beginIteration(nowMs: Long = clock()) {
        iterationDue.clear()
        timers.forEach { timer ->
            val id = timer.getValidId()
            val end = idToTimerEnd[id] ?: return@forEach
            if (!timer.isScheduled) {
                val due = nowMs > end
                iterationDue[id] = due
                if (due && timer.restartWhenReached) idToTimerEnd[id] = timer.relativeEnd(nowMs)
                return@forEach
            }
            val plan = CronSchedule.parseOrNull(checkNotNull(timer.cronExpression)) ?: return@forEach
            if (nowMs < end) { iterationDue[id] = false; return@forEach }
            val occurrence = if (nowMs - end < CronSchedule.MINUTE_MS) end else plan.occurrenceAt(nowMs, zone)
            val due = occurrence != null && occurrence >= end && occurrence > (armedAt[id] ?: Long.MIN_VALUE) &&
                occurrence > (lastConsumed[id] ?: Long.MIN_VALUE)
            iterationDue[id] = due
            if (due) idToTimerEnd[id] = checkNotNull(occurrence)
            else idToTimerEnd[id] = plan.nextAfter(maxOf(nowMs, lastConsumed[id] ?: Long.MIN_VALUE), zone) ?: Long.MAX_VALUE
        }
    }

    fun nextDeadlineDelay(nowMs: Long): Long? = timers.asSequence().mapNotNull { timer ->
        val end = idToTimerEnd[timer.getValidId()] ?: return@mapNotNull null
        if (end == Long.MAX_VALUE) return@mapNotNull null
        if (timer.isScheduled) {
            // An unconsumed calendar occurrence expires at the end of its minute, even if another
            // AND condition never becomes true. Wake then to schedule the next occurrence.
            val deadline = if (nowMs >= end && nowMs - end < CronSchedule.MINUTE_MS) end + CronSchedule.MINUTE_MS else end
            (deadline - nowMs).coerceAtLeast(0L)
        } else if (end >= nowMs) (end - nowMs).coerceAtMost(Long.MAX_VALUE - 1) + 1 else null
    }.minOrNull()

    override fun consumeScheduledTimer(condition: TriggerCondition.OnTimerReached, occurrenceMs: Long?) {
        if (!condition.isScheduled || occurrenceMs == null) return
        val id = condition.getValidId()
        lastConsumed[id] = maxOf(lastConsumed[id] ?: Long.MIN_VALUE, occurrenceMs)
        // A rule reaching its configured execution limit may already have disabled this timer.
        if (!idToTimerEnd.containsKey(id)) return
        idToTimerEnd[id] = CronSchedule.parseOrNull(checkNotNull(condition.cronExpression))
            ?.nextAfter(maxOf(clock(), checkNotNull(lastConsumed[id])), zone) ?: Long.MAX_VALUE
        iterationDue.remove(id)
    }

    override fun getTimerDue(conditionId: Long): Boolean? = iterationDue[conditionId]
    override fun getTimerEndMs(conditionId: Long): Long? = idToTimerEnd[conditionId]
    override fun setTimerStartToNow(condition: TriggerCondition.OnTimerReached) = arm(condition, clock())
    override fun setTimerToDisabled(conditionId: Long) {
        idToTimerEnd.remove(conditionId); iterationDue.remove(conditionId); armedAt.remove(conditionId)
    }
    fun onProcessingStopped() { idToTimerEnd.clear(); iterationDue.clear(); lastConsumed.clear(); armedAt.clear() }

    private fun arm(condition: TriggerCondition.OnTimerReached, now: Long) {
        val id = condition.getValidId()
        armedAt[id] = now
        iterationDue.remove(id)
        idToTimerEnd[id] = if (condition.isScheduled) CronSchedule.parseOrNull(checkNotNull(condition.cronExpression))
            ?.nextAfter(maxOf(now, lastConsumed[id] ?: Long.MIN_VALUE), zone) ?: Long.MAX_VALUE else condition.relativeEnd(now)
    }
    private fun TriggerCondition.OnTimerReached.relativeEnd(start: Long): Long =
        if (durationMs > 0 && Long.MAX_VALUE - durationMs < start) Long.MAX_VALUE else start + durationMs
}

/** Single-check branches share rule timers; waiting contexts own their entry-relative timers. */
internal fun RuleEvent.sharedTimerConditions(): List<Condition> = conditions + actions.filterIsInstance<ConditionalActionGroup>()
    .flatMap { it.conditionSet.conditions }
