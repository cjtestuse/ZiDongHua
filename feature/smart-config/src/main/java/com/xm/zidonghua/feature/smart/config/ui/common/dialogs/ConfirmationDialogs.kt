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
package com.xm.zidonghua.feature.smart.config.ui.common.dialogs

import android.content.Context
import android.content.DialogInterface
import androidx.annotation.StringRes
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay

import com.xm.zidonghua.feature.smart.config.R

import com.google.android.material.dialog.MaterialAlertDialogBuilder


fun Context.showCloseWithoutSavingDialog(onOkPressed: () -> Unit): Unit =
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.usability_discard_title)
        .setMessage(R.string.warning_dialog_message_close_without_saving)
        .setPositiveButton(R.string.usability_discard) { _, _ -> onOkPressed() }
        .setNegativeButton(R.string.usability_keep_editing, null)
        .create()
        .showAsOverlay()

internal fun Context.showDeleteEventWithAssociatedActionsDialog(onOkPressed: () -> Unit): Unit =
    showConfirmationDialog(
        title = R.string.dialog_overlay_title_warning,
        message = R.string.warning_dialog_message_event_delete_associated_action,
        onOkPressed = onOkPressed,
    )

internal fun Context.showDeleteConditionsWithAssociatedActionsDialog(onOkPressed: () -> Unit): Unit =
    showConfirmationDialog(
        title = R.string.dialog_overlay_title_warning,
        message = R.string.warning_dialog_message_condition_delete_associated_action,
        onOkPressed = onOkPressed,
    )

internal fun Context.showDeleteConfirmationDialog(onOkPressed: () -> Unit): Unit =
    showConfirmationDialog(
        title = R.string.dialog_overlay_title_warning,
        message = R.string.warning_dialog_message_delete,
        onOkPressed = onOkPressed,
    )

private fun Context.showConfirmationDialog(@StringRes title: Int, @StringRes message: Int, onOkPressed: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(R.string.toolbar_delete) { _: DialogInterface, _: Int ->
            onOkPressed()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .create()
        .showAsOverlay()
}
