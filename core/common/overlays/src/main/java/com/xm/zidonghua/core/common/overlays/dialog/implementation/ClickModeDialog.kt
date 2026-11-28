/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.core.common.overlays.dialog.implementation

import androidx.annotation.StyleRes
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.model.ClickMode

/** Shared click-mode catalog for creating and editing actions. */
class ClickModeDialog(@StyleRes theme: Int, onSelected: (ClickMode) -> Unit) : MultiChoiceDialog<ClickModeChoice>(
    theme, R.string.click_mode_title, ClickMode.presets.map(::ClickModeChoice), { onSelected(it.mode) },
)

class ClickModeChoice(val mode: ClickMode) : DialogChoice(
    title = mode.titleRes, description = mode.descriptionRes, iconId = R.drawable.ic_click,
)
