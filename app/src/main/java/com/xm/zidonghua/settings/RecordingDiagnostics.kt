/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.settings

import android.os.Build
import android.os.Process
import com.xm.zidonghua.R
import com.xm.zidonghua.recording.shizuku.RecordingInputFailure
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingController
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingStatus

internal fun recordingDiagnostics(controller: ShizukuRecordingController, selfTest: String? = null): String = buildString {
    append("reason=${controller.failure.value?.name ?: "NONE"}\n")
    if (!selfTest.isNullOrEmpty()) append("selfTest=$selfTest\n")
    append("status=${controller.status.value.name}\nAndroid=${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
    append("device=${Build.MANUFACTURER} ${Build.MODEL}\nABIs=${Build.SUPPORTED_ABIS.joinToString()}\n")
    append("app64Bit=${Process.is64Bit()}\nprobe=${controller.probeDetails}")
}

internal fun RecordingInputFailure.descriptionRes(): Int = when (this) {
    RecordingInputFailure.INPUT_PERMISSION -> R.string.shizuku_failure_input_permission
    RecordingInputFailure.NO_TOUCH_DEVICE -> R.string.shizuku_failure_no_touch_device
    RecordingInputFailure.NATIVE_LIBRARY -> R.string.shizuku_failure_native_library
    RecordingInputFailure.INPUT_STATE -> R.string.shizuku_failure_input_state
    RecordingInputFailure.PROBE_TIMEOUT -> R.string.shizuku_failure_probe_timeout
    RecordingInputFailure.SERVICE_CONNECTION -> R.string.shizuku_failed
    RecordingInputFailure.SERVICE_ERROR -> R.string.shizuku_failure_service_error
    RecordingInputFailure.ADB_REQUIRED -> R.string.shizuku_adb_required
}

internal fun ShizukuRecordingStatus.descriptionRes(): Int = when (this) {
    ShizukuRecordingStatus.NOT_INSTALLED -> R.string.shizuku_not_installed
    ShizukuRecordingStatus.NOT_RUNNING -> R.string.shizuku_not_running
    ShizukuRecordingStatus.NEED_PERMISSION -> R.string.shizuku_need_permission
    ShizukuRecordingStatus.ADB_REQUIRED -> R.string.shizuku_adb_required
    ShizukuRecordingStatus.AUTHORIZED -> R.string.shizuku_authorized
    ShizukuRecordingStatus.CHECKING -> R.string.shizuku_checking
    ShizukuRecordingStatus.AVAILABLE -> R.string.shizuku_available
    ShizukuRecordingStatus.INPUT_UNAVAILABLE -> R.string.shizuku_input_unavailable
    ShizukuRecordingStatus.FAILED -> R.string.shizuku_failed
}
