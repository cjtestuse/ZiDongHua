package com.xm.zidonghua.core.base.extensions

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import java.util.UUID

/** Hides clipboard previews on supported systems; this is not clipboard encryption. */
fun sensitiveTextClip(label: String, text: String): ClipData = ClipData.newPlainText(label, text).apply {
    description.extras = PersistableBundle().apply {
        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
    }
}

/** Only the temporary clip owned by this paste may be cleared; later user copies are preserved. */
fun ClipboardManager.withTemporaryText(text: String, paste: () -> Boolean): Boolean {
    val token = "ZiDongHua paste ${UUID.randomUUID()}"
    setPrimaryClip(sensitiveTextClip(token, text))
    var pasted = false
    try {
        pasted = paste()
        return pasted
    } finally {
        // Give asynchronous editors time to consume ACTION_PASTE. The delayed closure holds no text.
        if (pasted) Handler(Looper.getMainLooper()).postDelayed({ clearOwnedClip(token) }, 15_000L)
        else clearOwnedClip(token)
    }
}

private fun ClipboardManager.clearOwnedClip(token: String) {
    try {
        if (primaryClipDescription?.label?.toString() != token) return
        if (Build.VERSION.SDK_INT >= 28) clearPrimaryClip()
        else setPrimaryClip(sensitiveTextClip("", ""))
    } catch (_: SecurityException) {
        // Android may deny clipboard access while this app is in the background.
    }
}
