/*
 * Copyright (C) 2024 Kevin Buzeau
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
package com.xm.zidonghua.feature.help

import android.content.Context
import android.view.LayoutInflater
import androidx.appcompat.app.AlertDialog

import com.xm.zidonghua.core.ui.utils.getAppThemeContext
import com.xm.zidonghua.feature.help.databinding.DialogStopWithVolumeDownBinding

import com.google.android.material.dialog.MaterialAlertDialogBuilder


internal fun Context.createStopWithVolumeDownTipDialog(
    tipsRepository: TipsRepository,
    onDismissed: (() -> Unit)?,
): AlertDialog {

    val dialogContext = getAppThemeContext(R.style.AppTheme)
    val dialogViewBinding = DialogStopWithVolumeDownBinding.inflate(LayoutInflater.from(dialogContext))
    return MaterialAlertDialogBuilder(dialogContext)
        .setTitle(R.string.dialog_title_stop_hint)
        .setPositiveButton(R.string.button_understood, null)
        .setView(dialogViewBinding.root)
        .setOnDismissListener {
            val dontShowAgain = dialogViewBinding.buttonDontShowAgain.isChecked
            if (dontShowAgain) tipsRepository.dontShowTipAgain(Tip.STOP_WITH_VOLUME_DOWN)

            onDismissed?.invoke()
        }
        .create()

}
