package com.xm.zidonghua.scenarios.export

import androidx.fragment.app.Fragment
import com.xm.zidonghua.feature.backup.ui.BackupDialogFragment

/** Both entry points use the same scoped request and file picker; dependency closure stays in backup. */
internal fun Fragment.exportScenes(ids: Collection<Long>) {
    val selected = ids.distinct().filter { it > 0 }
    if (selected.isEmpty() || parentFragmentManager.isStateSaved ||
        parentFragmentManager.findFragmentByTag(BackupDialogFragment.FRAGMENT_TAG_BACKUP_DIALOG) != null) return
    BackupDialogFragment.newInstance(isImport = false, exportScenarios = selected)
        .show(parentFragmentManager, BackupDialogFragment.FRAGMENT_TAG_BACKUP_DIALOG)
}
