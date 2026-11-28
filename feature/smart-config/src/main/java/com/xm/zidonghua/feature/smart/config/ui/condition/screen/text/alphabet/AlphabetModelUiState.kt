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
package com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.alphabet

import androidx.annotation.StringRes
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRModel
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRModelState
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.getDescriptionResId
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.getDisplayNameResId


sealed class AlphabetSelectionItem {

    data class Header(
        @field:StringRes val text: Int,
    ) : AlphabetSelectionItem()

    data class Alphabet(
        @field:StringRes val alphabetName: Int,
        @field:StringRes val alphabetDesc: Int,
        val available: Boolean,
        val alphabet: OCRAlphabet,
        val selected: Boolean,
        val selectableWhenInstalled: Boolean = true,
    ): AlphabetSelectionItem()
}

internal fun OCRModel.Recognition.toUiState(selected: Boolean, selectable: Boolean = true): AlphabetSelectionItem.Alphabet =
    AlphabetSelectionItem.Alphabet(
        alphabet = alphabet,
        alphabetName = alphabet.getDisplayNameResId(),
        alphabetDesc = alphabet.getDescriptionResId(),
        available = state is OCRModelState.Installed,
        selected = selected,
        selectableWhenInstalled = selectable,
    )
