package com.xm.zidonghua.recording.shizuku

/** Stable diagnostics only: never include input events, device contents or arbitrary exception messages. */
enum class RecordingInputFailure {
    INPUT_PERMISSION, NO_TOUCH_DEVICE, NATIVE_LIBRARY, INPUT_STATE, PROBE_TIMEOUT,
    SERVICE_CONNECTION, SERVICE_ERROR, ADB_REQUIRED;

    companion object {
        fun fromRemote(value: String?): RecordingInputFailure =
            entries.firstOrNull { it.name == value } ?: SERVICE_ERROR
    }
}

internal class InputProbeException(val reason: RecordingInputFailure, val diagnostics: String = "") : Exception(reason.name)

internal fun missingTouchDeviceReason(capabilities: String): RecordingInputFailure =
    if (capabilities.contains("Permission denied", ignoreCase = true) ||
        capabilities.contains("Operation not permitted", ignoreCase = true)) RecordingInputFailure.INPUT_PERMISSION
    else RecordingInputFailure.NO_TOUCH_DEVICE
