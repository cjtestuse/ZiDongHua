package com.xm.zidonghua.settings.models

import android.app.Service
import android.content.Intent
import android.os.*
import android.graphics.*
import com.xm.zidonghua.core.detection.NativeDetector
import java.io.File
import java.util.UUID

/** Untrusted native model loading never runs in the automation/UI process. Not exported. */
class OCRModelValidationService : Service() {
    override fun onBind(intent: Intent?): IBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(DESCRIPTOR)
            val detect = data.readString().orEmpty()
            val recognize = data.readString().orEmpty()
            val alphabet = data.readString().orEmpty()
            val success = runCatching {
                val path = File(recognize).canonicalFile
                require(path.parentFile == File(cacheDir, "ocr-imports").canonicalFile)
                require(UUID.fromString(path.name).toString() == path.name)
                require(File(detect).canonicalFile == File(filesDir, "models/offline/bundled/detect").canonicalFile)
                val detector = NativeDetector.newInstance() ?: return@runCatching false
                detector.use {
                    it.init()
                    if (!it.loadTextDetectionModels(detect, mapOf(alphabet to path.path))) return@use false
                    val image = Bitmap.createBitmap(640, 160, Bitmap.Config.ARGB_8888)
                    try {
                        Canvas(image).apply {
                            drawColor(Color.WHITE)
                            drawText("Abc123", 24f, 106f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = Color.BLACK; textSize = 72f; typeface = Typeface.DEFAULT
                            })
                        }
                        it.setScreenBitmap(image)
                        try { it.detectText("Abc123", alphabet, Rect(0, 0, 640, 160), 0) }
                        finally { it.releaseScreenBitmap(image) }
                    } finally { image.recycle() }
                    true
                }
            }.getOrDefault(false)
            reply?.writeNoException()
            reply?.writeInt(if (success) 1 else 0)
            return true
        }
    }
    override fun onDestroy() {
        super.onDestroy()
        Process.killProcess(Process.myPid())
    }
    companion object { const val DESCRIPTOR = "com.xm.zidonghua.ocr.validation" }
}
