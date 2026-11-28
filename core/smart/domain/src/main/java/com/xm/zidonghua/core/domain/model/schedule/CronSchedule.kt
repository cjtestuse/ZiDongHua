package com.xm.zidonghua.core.domain.model.schedule

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** A local, minute-resolution calendar plan. It never executes commands or starts a service. */
class CronSchedule private constructor(
    val expression: String,
    val fields: List<String>,
    private val values: List<Set<Int>>,
) {
    val minutes: Set<Int> get() = values[0]
    val hours: Set<Int> get() = values[1]
    val days: Set<Int> get() = values[2]
    val months: Set<Int> get() = values[3]
    val weekdays: Set<Int> get() = values[4]
    private val slots = hours.sorted().flatMap { hour -> minutes.sorted().map { hour * 60 + it } }
    private val dayWildcard = '*' in fields[2]
    private val weekdayWildcard = '*' in fields[4]

    /** Strictly after the supplied instant; a newly enabled plan does not replay this minute. */
    fun nextAfter(afterMs: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        if (afterMs > Long.MAX_VALUE - SEARCH_DAYS * DAY_MS || afterMs < Long.MIN_VALUE + SEARCH_DAYS * DAY_MS) return null
        val local = GregorianCalendar(zone).apply { timeInMillis = afterMs }
        val date = GregorianCalendar(UTC).apply {
            clear(); set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        }
        // Eight years covers even a leap day across a non-leap century. Work is bounded by days,
        // not a minute-by-minute scan of several years.
        repeat(SEARCH_DAYS) {
            if (matchesDate(date)) {
                val midnight = date.timeInMillis
                val offsets = offsetsForDay(midnight, zone)
                for (slot in slots) {
                    val candidate = firstValidInstant(midnight + slot * MINUTE_MS, offsets, zone) ?: continue
                    if (candidate > afterMs) return candidate
                }
            }
            date.add(Calendar.DAY_OF_MONTH, 1)
        }
        return null
    }

    /** Current matching minute, if any. Ambiguous local minutes are admitted only once. */
    fun occurrenceAt(nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        val local = GregorianCalendar(zone).apply { timeInMillis = nowMs }
        if (!matchesDate(local) || local.get(Calendar.HOUR_OF_DAY) !in hours || local.get(Calendar.MINUTE) !in minutes) return null
        val wallMinute = GregorianCalendar(UTC).apply {
            clear(); set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH),
                local.get(Calendar.HOUR_OF_DAY), local.get(Calendar.MINUTE))
        }.timeInMillis
        val first = firstValidInstant(wallMinute, offsetsForDay(wallMinute, zone), zone) ?: return null
        return first.takeIf { nowMs >= it && nowMs - it < MINUTE_MS }
    }

    private fun matchesDate(calendar: Calendar): Boolean {
        if (calendar.get(Calendar.MONTH) + 1 !in months) return false
        val day = calendar.get(Calendar.DAY_OF_MONTH) in days
        val weekday = (calendar.get(Calendar.DAY_OF_WEEK) - 1) in weekdays
        return when {
            dayWildcard || weekdayWildcard -> day && weekday
            else -> day || weekday
        }
    }

    private fun offsetsForDay(wallMs: Long, zone: TimeZone): Set<Int> = setOf(
        zone.rawOffset, zone.getOffset(wallMs - 2 * DAY_MS), zone.getOffset(wallMs), zone.getOffset(wallMs + 2 * DAY_MS),
    )

    private fun firstValidInstant(wallMs: Long, offsets: Set<Int>, zone: TimeZone): Long? = offsets.asSequence()
        .map { wallMs - it }.filter { instant -> instant + zone.getOffset(instant) == wallMs }.minOrNull()

    companion object {
        const val MINUTE_MS = 60_000L
        private const val DAY_MS = 86_400_000L
        private const val SEARCH_DAYS = 366 * 8 + 2
        private val UTC = TimeZone.getTimeZone("UTC")
        private val whitespace = Regex("[\\s\\p{Zs}]+")
        private val cache = object : LinkedHashMap<String, CronSchedule>(32, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CronSchedule>?) = size > 32
        }
        private val monthNames = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
        private val weekNames = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
        private val maximumDays = listOf(31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)

        fun parseOrNull(expression: String): CronSchedule? = try { parse(expression) } catch (_: CronValidationException) { null }

        fun parse(expression: String): CronSchedule {
            if (expression.length > 256) throw CronValidationException(CronError.TOO_LONG)
            // Chinese keyboards can emit full-width ASCII even for typed cron punctuation.
            // Normalize in the shared parser so validation, previews and execution agree.
            val ascii = expression.map { character ->
                if (character in '\uFF01'..'\uFF5E') (character.code - 0xFEE0).toChar() else character
            }.joinToString("")
            val normalized = ascii.replace(whitespace, " ").trim().uppercase(Locale.ROOT)
            synchronized(cache) { cache[normalized]?.let { return it } }
            val fields = normalized.split(' ')
            if (fields.size != 5 || fields.any { it.isEmpty() }) throw CronValidationException(CronError.FIELD_COUNT)
            val limits = listOf(0..59, 0..23, 1..31, 1..12, 0..7)
            val parsed = fields.mapIndexed { index, field -> parseField(field, limits[index], index) }
            val result = CronSchedule(normalized, fields, parsed)
            // If both day fields are restricted, weekday matches make otherwise impossible dates valid.
            val requiresDay = result.weekdayWildcard || result.dayWildcard
            if (requiresDay && result.months.none { month -> result.days.any { it <= maximumDays[month - 1] } })
                throw CronValidationException(CronError.NO_DATE)
            synchronized(cache) { cache[normalized] = result }
            return result
        }

        private fun parseField(field: String, range: IntRange, index: Int): Set<Int> {
            val result = sortedSetOf<Int>()
            fun number(raw: String): Int {
                val alias = when (index) {
                    3 -> monthNames.indexOf(raw).takeIf { it >= 0 }?.plus(1)
                    4 -> weekNames.indexOf(raw).takeIf { it >= 0 }
                    else -> null
                }
                val value = alias ?: raw.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()
                    ?: throw CronValidationException(CronError.SYNTAX, index)
                if (value !in range) throw CronValidationException(CronError.RANGE, index)
                return value
            }
            val parts = field.split(',')
            for (part in parts) {
                val split = part.split('/')
                if (split.size > 2 || split.any { it.isEmpty() }) throw CronValidationException(CronError.SYNTAX, index)
                val step = if (split.size == 2) split[1].takeIf { it.all(Char::isDigit) }?.toIntOrNull()
                    ?.takeIf { it in 1..(range.last - range.first + 1) }
                    ?: throw CronValidationException(CronError.STEP, index) else 1
                val span = split[0]
                val bounds = if (span == "*") range else {
                    val ends = span.split('-')
                    when (ends.size) {
                        1 -> number(ends[0]).let { it..if (split.size == 2) range.last else it }
                        2 -> number(ends[0])..number(ends[1])
                        else -> throw CronValidationException(CronError.SYNTAX, index)
                    }
                }
                if (bounds.first > bounds.last) throw CronValidationException(CronError.RANGE, index)
                for (value in bounds step step) result.add(if (index == 4 && value == 7) 0 else value)
            }
            if (result.isEmpty()) throw CronValidationException(CronError.SYNTAX, index)
            return result.toSet()
        }
    }
}

enum class CronError { FIELD_COUNT, SYNTAX, RANGE, STEP, NO_DATE, TOO_LONG }
class CronValidationException(val error: CronError, val fieldIndex: Int? = null) : IllegalArgumentException(error.name)
