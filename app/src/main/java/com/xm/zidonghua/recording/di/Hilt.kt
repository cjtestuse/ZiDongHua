package com.xm.zidonghua.recording.di
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
@EntryPoint
@InstallIn(SingletonComponent::class)
interface RecordingCaptureEntryPoint {
    fun androidActionExecutor(): com.xm.zidonghua.core.common.actions.AndroidActionExecutor
    fun gestureActionExecutor(): com.xm.zidonghua.core.common.actions.sequence.GestureActionExecutor
    fun editionRepository(): com.xm.zidonghua.feature.smart.config.domain.EditionRepository
    fun recordingInput(): com.xm.zidonghua.recording.domain.RecordingInput
    fun shizukuRecordingController(): com.xm.zidonghua.recording.shizuku.ShizukuRecordingController
}

@dagger.Module
@InstallIn(SingletonComponent::class)
object RecordingUiModule {
    @dagger.Provides
    fun recordingUi(): com.xm.zidonghua.feature.smart.config.ui.recording.RecordingUi = object : com.xm.zidonghua.feature.smart.config.ui.recording.RecordingUi {
        override fun recorder(draft: com.xm.zidonghua.core.domain.recording.RecordingDraft) = com.xm.zidonghua.recording.ui.RecorderMenu(draft)
        override fun touchRecorder(onRecorded: (com.xm.zidonghua.core.base.gesture.TouchGesture) -> Unit) = com.xm.zidonghua.recording.ui.TouchRecorderMenu(onRecorded)
    }
}
