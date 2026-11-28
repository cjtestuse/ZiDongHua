package com.xm.zidonghua.core.ui.bindings.dropdown

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

import com.xm.zidonghua.core.ui.R
import java.math.BigDecimal

open class DropdownItem(
    @field:StringRes val title: Int,
    @field:StringRes val helperText: Int? = null,
    @field:DrawableRes val icon: Int? = null,
)

sealed class TimeUnitDropDownItem(@StringRes title: Int) : DropdownItem(title) {
    data object Milliseconds : TimeUnitDropDownItem(R.string.dropdown_label_time_unit_ms)
    data object Seconds : TimeUnitDropDownItem(R.string.dropdown_label_time_unit_s)
    data object Minutes : TimeUnitDropDownItem(R.string.dropdown_label_time_unit_min)
    data object Hours : TimeUnitDropDownItem(R.string.dropdown_label_time_unit_h)
}

val timeUnitDropdownItems: List<TimeUnitDropDownItem>
    get() = listOf(
        TimeUnitDropDownItem.Milliseconds,
        TimeUnitDropDownItem.Seconds,
        TimeUnitDropDownItem.Minutes,
        TimeUnitDropDownItem.Hours,
    )

fun Long?.toDurationMs(unit: TimeUnitDropDownItem): Long = this?.toString().parseDurationMs(unit)

/** Millisecond precision, rounded once. Never wrap an overflowing duration into a valid value. */
fun String?.parseDurationMs(unit: TimeUnitDropDownItem): Long = try {
    val value = this?.takeIf { it.length <= 64 && it.matches(Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")) }?.toBigDecimalOrNull()
    if (value == null || value.signum() < 0) -1L
    else value.multiply(BigDecimal.valueOf(unit.millisecondsPerUnit()))
        .setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
} catch (_: ArithmeticException) { -1L }

private fun TimeUnitDropDownItem.millisecondsPerUnit(): Long = when (this) {
    TimeUnitDropDownItem.Seconds -> 1.seconds.inWholeMilliseconds
    TimeUnitDropDownItem.Minutes -> 1.minutes.inWholeMilliseconds
    TimeUnitDropDownItem.Hours -> 1.hours.inWholeMilliseconds
    else -> 1L
}

fun Long?.findAppropriateTimeUnit(): TimeUnitDropDownItem =
    when {
        this == null || this <= 0L -> TimeUnitDropDownItem.Milliseconds
        this % 1.hours.inWholeMilliseconds == 0L -> TimeUnitDropDownItem.Hours
        this % 1.minutes.inWholeMilliseconds == 0L -> TimeUnitDropDownItem.Minutes
        this % 1.seconds.inWholeMilliseconds == 0L -> TimeUnitDropDownItem.Seconds
        else -> TimeUnitDropDownItem.Milliseconds
    }

fun TimeUnitDropDownItem.formatDuration(durationMs: Long): String =
    if (durationMs < 0) "" else BigDecimal.valueOf(durationMs)
        .divide(BigDecimal.valueOf(millisecondsPerUnit()), 12, java.math.RoundingMode.HALF_UP)
        .stripTrailingZeros().toPlainString()
