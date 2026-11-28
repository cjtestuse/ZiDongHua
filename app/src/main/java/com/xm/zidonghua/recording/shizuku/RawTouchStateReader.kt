/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.recording.shizuku

import android.content.Context
import android.os.Build
import android.os.Process
import androidx.annotation.Keep
import java.io.File
import java.util.zip.ZipFile
import java.io.IOException

internal data class RawTouchSlot(val x: Int, val y: Int, val trackingId: Int)
internal data class RawTouchState(
    val selectedSlot: Int,
    val slots: List<RawTouchSlot>,
    val protocol: RawTouchProtocol = RawTouchProtocol.TYPE_B,
    val contactsKnown: Boolean = true,
)

internal fun decodeRawTouchState(values: IntArray): RawTouchState? {
    if (values.size < 4) return null
    val protocol = when (values[0]) { 0 -> RawTouchProtocol.TYPE_A; 1 -> RawTouchProtocol.TYPE_B; else -> return null }
    val count = values[2]
    if (count !in 1..32 || values[1] !in 0 until count || values.size != 4 + count * 3 || values[3] !in 0..1) return null
    if (protocol == RawTouchProtocol.TYPE_A && count != 1) return null
    if (protocol == RawTouchProtocol.TYPE_B && values[3] != 1) return null
    return RawTouchState(values[1], List(count) { i ->
        RawTouchSlot(values[4 + i * 3], values[5 + i * 3], values[6 + i * 3])
    }, protocol, values[3] == 1)
}

/** Used solely in the already-authorized Shizuku shell worker, once each capture starts. */
@Keep
internal object RawTouchStateReader {
    private var loaded = false

    @Synchronized fun read(context: Context, path: String): RawTouchState {
        check(isAdbShellUid(Process.myUid()))
        if (!loaded) {
            // Shizuku's APK class loader need not include the application's native search path.
            val info = context.applicationInfo
            val abis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
            val candidates = nativeLibraryCandidates(info.nativeLibraryDir, listOf(info.sourceDir) + info.splitSourceDirs.orEmpty(), abis.toList())
            if (!tryNativeLibraryCandidates(candidates, System::load)) throw InputProbeException(RecordingInputFailure.NATIVE_LIBRARY, "nativeCandidates=${candidates.size};worker64Bit=${Process.is64Bit()}")
            loaded = true
        }
        val values = try { readSlotStateNative(path) }
        catch (failure: IOException) {
            val code = failure.message.orEmpty().takeIf { it.matches(Regex("[A-Z_]+:[A-Z_]+:[0-9]+")) }.orEmpty()
            throw InputProbeException(if (code.startsWith("INPUT_PERMISSION:")) RecordingInputFailure.INPUT_PERMISSION else RecordingInputFailure.INPUT_STATE, code)
        }
        return values?.let(::decodeRawTouchState) ?: throw InputProbeException(RecordingInputFailure.INPUT_STATE)
    }

    private external fun readSlotStateNative(path: String): IntArray?
}

internal fun nativeLibraryCandidates(directory: String?, apks: List<String>, abis: List<String>): List<String> = buildList {
    directory?.let { File(it, "librecording_input.so").takeIf(File::isFile)?.let { file -> add(file.absolutePath) } }
    for (path in apks) runCatching {
        ZipFile(path).use { apk ->
            for (abi in abis) if (apk.getEntry("lib/$abi/librecording_input.so") != null) add("$path!/lib/$abi/librecording_input.so")
        }
    }
}.distinct()

internal fun tryNativeLibraryCandidates(candidates: List<String>, loader: (String) -> Unit): Boolean {
    for (candidate in candidates) try {
        loader(candidate)
        return true
    } catch (_: UnsatisfiedLinkError) { /* A different APK/native directory may be readable by shell. */ }
      catch (_: SecurityException) { /* Try only the owning application's other library locations. */ }
    return false
}
