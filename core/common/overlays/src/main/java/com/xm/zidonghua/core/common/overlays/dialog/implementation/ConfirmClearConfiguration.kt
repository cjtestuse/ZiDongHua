package com.xm.zidonghua.core.common.overlays.dialog.implementation

import android.content.Context
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.core.ui.R

/** Confirmation is shared; callers modify their draft only after the positive button. */
fun Context.confirmClearConfiguration(@StringRes title: Int, message: String, onConfirmed: () -> Unit): AlertDialog =
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(message)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.configuration_clear) { _, _ -> onConfirmed() }
        .create().also { it.showAsOverlay() }
