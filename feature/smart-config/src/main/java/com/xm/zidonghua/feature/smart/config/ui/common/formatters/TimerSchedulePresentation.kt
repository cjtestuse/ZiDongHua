package com.xm.zidonghua.feature.smart.config.ui.common.formatters

import android.content.Context
import com.xm.zidonghua.core.domain.model.schedule.CronError
import com.xm.zidonghua.core.domain.model.schedule.CronSchedule
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer.TimerCalendarPreview
import java.util.Locale

internal fun Context.describeTimerSchedule(plan: CronSchedule): String {
    val minute = plan.minutes.singleOrNull()
    val hour = plan.hours.singleOrNull()
    val time = if (minute != null && hour != null) String.format(Locale.ROOT, "%02d:%02d", hour, minute) else null
    if (time != null && plan.fields[3] == "*") {
        if (plan.fields[2] == "*" && plan.fields[4] == "*") return getString(R.string.timer_schedule_daily_summary, time)
        if (plan.fields[2] == "*") {
            val labels = resources.getStringArray(R.array.timer_schedule_weekdays)
            val days = plan.weekdays.sortedBy { if (it == 0) 7 else it }.joinToString("、") { labels[if (it == 0) 6 else it - 1] }
            return getString(R.string.timer_schedule_weekly_summary, days, time)
        }
        if (plan.fields[4] == "*" && plan.days.size == 1) return getString(R.string.timer_schedule_monthly_summary, plan.days.single(), time)
    }
    return getString(R.string.timer_schedule_cron_summary, plan.expression)
}
internal fun Context.timerScheduleError(preview: TimerCalendarPreview): String? {
    if (preview.emptyWeekdays) return getString(R.string.timer_schedule_choose_weekday)
    return preview.error?.error?.let { error -> getString(when (error) {
        CronError.FIELD_COUNT -> R.string.timer_schedule_error_count
        CronError.SYNTAX -> R.string.timer_schedule_error_syntax
        CronError.RANGE -> R.string.timer_schedule_error_range
        CronError.STEP -> R.string.timer_schedule_error_step
        CronError.NO_DATE -> R.string.timer_schedule_error_date
        CronError.TOO_LONG -> R.string.timer_schedule_error_length
    }) }
}
