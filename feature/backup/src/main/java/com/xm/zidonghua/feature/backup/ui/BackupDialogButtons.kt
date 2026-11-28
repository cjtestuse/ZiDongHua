package com.xm.zidonghua.feature.backup.ui

import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.xm.zidonghua.feature.backup.R

/** Present only actions that are available in the existing backup state. */
fun AlertDialog.renderBackupButtons(state: BackupDialogUiState) {
    getButton(AlertDialog.BUTTON_POSITIVE).apply {
        isVisible = state.dialogOkButtonEnabled
        isEnabled = state.dialogOkButtonEnabled
        setText(R.string.backup_done)
    }
    getButton(AlertDialog.BUTTON_NEGATIVE).apply {
        isVisible = state.dialogCancelButtonEnabled
        isEnabled = state.dialogCancelButtonEnabled
        setText(if (state.fileSelectionVisibility == View.VISIBLE) android.R.string.cancel else R.string.backup_close)
    }
}
