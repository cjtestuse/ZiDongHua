package com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer

import androidx.annotation.StringRes
import com.xm.zidonghua.core.domain.model.schedule.CronSchedule
import com.xm.zidonghua.core.domain.model.schedule.CronValidationException
import com.xm.zidonghua.core.ui.bindings.dropdown.DropdownItem
import com.xm.zidonghua.feature.smart.config.R
import java.util.TimeZone

enum class TimerScheduleMode(@param:StringRes val title: Int) {
    DELAY(R.string.timer_mode_delay), DAILY(R.string.timer_mode_daily), WEEKLY(R.string.timer_mode_weekly),
    MONTHLY(R.string.timer_mode_monthly), CRON(R.string.timer_mode_cron);
}
class TimerScheduleModeItem(val mode: TimerScheduleMode) : DropdownItem(mode.title)
internal data class TimerCalendarConfiguration(
    val mode: TimerScheduleMode,
    val hour: Int,
    val minute: Int,
    val weekdays: Set<Int>,
    val monthDay: Int,
    val expression: String,
    val finiteRuleLimit: Int?,
)
internal data class TimerCalendarPreview(
    val plan: CronSchedule? = null,
    val nextTimes: List<Long> = emptyList(),
    val zoneId: String = TimeZone.getDefault().id,
    val error: CronValidationException? = null,
    val emptyWeekdays: Boolean = false,
)
internal fun calendarPreview(configuration: TimerCalendarConfiguration, now: Long, zone: TimeZone): TimerCalendarPreview {
    if (configuration.mode == TimerScheduleMode.DELAY) return TimerCalendarPreview()
    if (configuration.mode == TimerScheduleMode.WEEKLY && configuration.weekdays.isEmpty())
        return TimerCalendarPreview(emptyWeekdays = true, zoneId = zone.id)
    val plan = try { CronSchedule.parse(configuration.expression) } catch (error: CronValidationException) {
        return TimerCalendarPreview(error = error, zoneId = zone.id)
    }
    var cursor = now
    val nextTimes = buildList {
        repeat(3) { plan.nextAfter(cursor, zone)?.let { add(it); cursor = it } }
    }
    return TimerCalendarPreview(plan, nextTimes, zone.id)
}
internal fun CronSchedule.initialEditorMode(): TimerScheduleMode = when {
    minutes.size != 1 || hours.size != 1 || fields[3] != "*" -> TimerScheduleMode.CRON
    fields[2] == "*" && fields[4] == "*" -> TimerScheduleMode.DAILY
    fields[2] == "*" -> TimerScheduleMode.WEEKLY
    fields[4] == "*" && days.size == 1 -> TimerScheduleMode.MONTHLY
    else -> TimerScheduleMode.CRON
}
