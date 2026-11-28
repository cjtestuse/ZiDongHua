/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.core.ui.model

import android.content.Context
import androidx.annotation.StringRes
import com.xm.zidonghua.core.ui.R

/** Shared editing presets. The action remains one item, using its existing repeat parameters. */
enum class ClickMode(@StringRes val titleRes: Int, @StringRes val descriptionRes: Int) {
    Single(R.string.click_mode_single, R.string.click_mode_single_desc),
    Double(R.string.click_mode_double, R.string.click_mode_double_desc),
    Triple(R.string.click_mode_triple, R.string.click_mode_triple_desc),
    LongPress(R.string.click_mode_long_press, R.string.click_mode_long_press_desc),
    Custom(R.string.click_mode_custom, R.string.click_mode_custom_desc);

    fun name(context: Context): String = context.getString(titleRes)

    fun applyTo(current: ClickModeValues): ClickModeValues {
        if (this == Custom) return current
        val press = if (this == LongPress) LONG_PRESS_MS else current.pressDurationMs
            .takeIf { it in 1 until LONG_PRESS_MS } ?: 1L
        return ClickModeValues(press, when (this) { Double -> 2; Triple -> 3; else -> 1 }, false,
            if (this == Double || this == Triple) MULTI_CLICK_DELAY_MS else 0L)
    }

    companion object {
        const val LONG_PRESS_MS = 500L
        const val MULTI_CLICK_DELAY_MS = 100L
        val presets: List<ClickMode> = listOf(Single, Double, Triple, LongPress)
        fun infer(values: ClickModeValues): ClickMode = when {
            values.infinite || values.pressDurationMs <= 0 -> Custom
            values.count > 1 && values.pressDurationMs >= LONG_PRESS_MS -> Custom
            values.count == 2 -> Double
            values.count == 3 -> Triple
            values.count != 1 -> Custom
            values.pressDurationMs >= LONG_PRESS_MS -> LongPress
            else -> Single
        }
    }
}

data class ClickModeValues(val pressDurationMs: Long, val count: Int, val infinite: Boolean, val delayMs: Long)

fun ClickMode.resolveName(context: Context, currentName: String?, vararg legacyNames: String): String =
    if (currentName.isNullOrBlank() || currentName in ClickMode.entries.map { it.name(context) } || currentName in legacyNames)
        name(context) else currentName
