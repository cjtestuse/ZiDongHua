package com.xm.zidonghua.feature.smart.config.ui.recording

import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.feature.smart.config.ui.action.brief.showManualRecordingItem
import dagger.hilt.EntryPoints

fun BaseOverlay.openInsertion(rules: Boolean, index: Int, record: Boolean) {
    // Check before creating an insertion draft: hidden controls must not leave phantom edits.
    if (record && !com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(context)) return
    val entry = EntryPoints.get(context.applicationContext, RecordingEntryPoint::class.java)
    val draft = entry.editionRepository().recordingDraft(context, rules, index)
    if (record) overlayManager.navigateTo(context, entry.recordingUi().recorder(draft), hideCurrent = true)
    else { draft.confirm(); showManualRecordingItem(draft) }
}
