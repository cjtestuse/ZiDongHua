package com.xm.zidonghua.feature.smart.config.ui.common

import com.xm.zidonghua.core.ui.bindings.dialogs.setActionLabel

import androidx.appcompat.widget.TooltipCompat
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import com.xm.zidonghua.feature.smart.config.R

internal fun IncludeDialogNavigationTopBarBinding.setDraftCompletion() {
    buttonSave.setActionLabel(R.string.config_finish)
    buttonSave.contentDescription = root.context.getString(R.string.config_finish_draft)
    TooltipCompat.setTooltipText(buttonSave, buttonSave.contentDescription)
    DraftCompletionGuide(this).install()
}
