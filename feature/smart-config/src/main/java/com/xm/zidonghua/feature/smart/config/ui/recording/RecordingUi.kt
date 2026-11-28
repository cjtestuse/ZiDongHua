package com.xm.zidonghua.feature.smart.config.ui.recording

import com.xm.zidonghua.core.base.gesture.TouchGesture
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.domain.recording.RecordingDraft
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** App-owned input capture; feature editors own rule/action drafts and all configuration. */
interface RecordingUi {
    fun recorder(draft: RecordingDraft): OverlayMenu
    fun touchRecorder(onRecorded: (TouchGesture) -> Unit): OverlayMenu
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RecordingEntryPoint {
    fun recordingUi(): RecordingUi
    fun editionRepository(): EditionRepository
}
