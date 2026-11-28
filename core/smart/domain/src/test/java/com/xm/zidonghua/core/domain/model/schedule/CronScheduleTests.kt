package com.xm.zidonghua.core.domain.model.schedule

import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class CronScheduleTests {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun time(value: String) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply { timeZone = utc }.parse(value)!!.time
    private fun next(expression: String, after: String, expected: String, zone: TimeZone = utc) {
        assertEquals(expression, time(expected), CronSchedule.parse(expression).nextAfter(time(after), zone))
    }
    @Test fun `daily timing uses calendar time and excludes the activation instant`() {
        next("0 8 * * *", "2026-10-22 07:59:59", "2026-10-22 08:00:00")
        next("0 8 * * *", "2026-10-22 08:00:00", "2026-10-23 08:00:00")
        next("0 8 * * *", "2026-10-22 08:00:30", "2026-10-23 08:00:00")
        next("0 8 * * *", "2026-10-22 23:59:59", "2026-10-23 00:00:00", TimeZone.getTimeZone("Asia/Shanghai"))
    }
    @Test fun `steps lists ranges and named weekdays or months work together`() {
        next("*/15 9-17 * * MON-FRI", "2026-10-23 17:59:59", "2026-10-26 09:00:00")
        next("5,35 8,20 * JAN,MAR *", "2026-01-01 08:05:00", "2026-01-01 08:35:00")
        next("5/20 * * * *", "2026-10-22 08:05:00", "2026-10-22 08:25:00")
        next("0 8 * * 7", "2026-10-24 08:00:00", "2026-10-25 08:00:00")
    }
    @Test fun `day of month and weekday follow cron OR semantics when both are restricted`() {
        next("0 8 1 * MON", "2026-10-22 08:00:00", "2026-10-26 08:00:00")
        next("0 8 1 * MON", "2026-10-31 08:00:00", "2026-11-01 08:00:00")
        next("0 8 */2 * MON", "2026-10-26 08:00:00", "2026-11-09 08:00:00")
    }
    @Test fun `monthly nonexistent dates skip months and leap days cross a nonleap century`() {
        next("0 8 31 * *", "2026-04-01 00:00:00", "2026-05-31 08:00:00")
        next("0 8 29 2 *", "2096-02-29 08:00:00", "2104-02-29 08:00:00")
        assertNull(CronSchedule.parseOrNull("0 8 30 2 *"))
        assertNotNull(CronSchedule.parseOrNull("0 8 30 2 MON"))
    }
    @Test fun `nonexistent DST local times are skipped and repeated local minutes run once`() {
        val ny = TimeZone.getTimeZone("America/New_York")
        next("30 2 * * *", "2026-03-08 06:59:59", "2026-03-09 06:30:00", ny)
        next("30 1 * * *", "2026-11-01 04:00:00", "2026-11-01 05:30:00", ny)
        next("30 1 * * *", "2026-11-01 05:30:00", "2026-11-02 06:30:00", ny)
        val plan = CronSchedule.parse("30 1 * * *")
        assertNotNull(plan.occurrenceAt(time("2026-11-01 05:30:45"), ny))
        assertNull(plan.occurrenceAt(time("2026-11-01 06:30:45"), ny))
    }
    @Test fun `matching is limited to its actual minute`() {
        val plan = CronSchedule.parse("0 8 * * *")
        assertEquals(time("2026-10-22 08:00:00"), plan.occurrenceAt(time("2026-10-22 08:00:59"), utc))
        assertNull(plan.occurrenceAt(time("2026-10-22 08:01:00"), utc))
        assertNull(plan.occurrenceAt(time("2026-10-22 07:59:59"), utc))
    }
    @Test fun `invalid expressions never silently become a permissive schedule`() {
        val invalid = listOf("", "* * * *", "0 * * * * *", "60 * * * *", "0 24 * * *", "0 8 0 * *", "0 8 * 13 *", "0 8 * * 8", "*/0 * * * *", "*/-1 * * * *", "*/999 * * * *", "0, * * * *", "0 8 1-0 * *", "0 8 * * ?", "0 8 L * *", "0 8 * * MON#2", "0 8 * * FRI-MON", "0 8 * XYZ *", "99999999999999 * * * *", "x".repeat(257))
        invalid.forEach { assertNull(it, CronSchedule.parseOrNull(it)) }
    }
    @Test fun `whitespace and case normalize without changing the plan`() {
        val a = CronSchedule.parse("  0\t8  * * mon-fri  ")
        assertEquals("0 8 * * MON-FRI", a.expression)
        assertEquals(setOf(1, 2, 3, 4, 5), a.weekdays)
        assertSame(a, CronSchedule.parse("0 8 * * MON-FRI"))
    }
    @Test fun `full width keyboard input and unicode spaces preserve the actual schedule`() {
        val typed = "　０，３０\u00a0８－１０　＊　＊　ｍｏｎ－ｆｒｉ　"
        val plan = CronSchedule.parse(typed)
        assertEquals("0,30 8-10 * * MON-FRI", plan.expression)
        assertSame(plan, CronSchedule.parse(plan.expression))
        next(typed, "2026-10-23 10:30:00", "2026-10-26 08:00:00")
        next("＊／１５　＊　＊　＊　＊", "2026-10-23 10:00:00", "2026-10-23 10:15:00")
    }
    @Test fun `full width normalization never makes malformed or out of range schedules valid`() {
        listOf("＊　＊　＊　＊", "６０　＊　＊　＊　＊", "＊／０　＊　＊　＊　＊", "０　８　＊　＊　？")
            .forEach { assertNull(it, CronSchedule.parseOrNull(it)) }
    }
}
