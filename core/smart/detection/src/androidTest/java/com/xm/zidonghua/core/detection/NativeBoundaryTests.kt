package com.xm.zidonghua.core.detection

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs against the real JNI library, including failed calls followed by a successful call. */
@RunWith(AndroidJUnit4::class)
class NativeBoundaryTests {
    @Test fun initializationAndCloseAreIdempotent() {
        val detector = checkNotNull(NativeDetector.newInstance())
        val field = NativeDetector::class.java.getDeclaredField("nativePtr").apply { isAccessible = true }
        detector.init()
        val pointer = field.getLong(detector)
        assertTrue(pointer != 0L && pointer != -1L)
        detector.init()
        assertEquals(pointer, field.getLong(detector))
        detector.close(); detector.close(); detector.init()
        assertEquals(0L, field.getLong(detector))
    }

    @Test fun mismatchedModelArraysReturnFailureWithoutAccessingNativeStrings() {
        val detector = checkNotNull(NativeDetector.newInstance())
        detector.init()
        try {
            val load = NativeDetector::class.java.getDeclaredMethod("loadDetectionModels",
                String::class.java, Array<String>::class.java, Array<String>::class.java).apply { isAccessible = true }
            assertEquals(false, load.invoke(detector, "fixture", arrayOf("LATIN"), emptyArray<String>()))
        } finally { detector.close() }
    }

    @Test fun invalidBitmapAndResizeDoNotPoisonSubsequentDetection() {
        val detector = checkNotNull(NativeDetector.newInstance())
        val frame = Bitmap.createBitmap(31, 17, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val reference = Bitmap.createBitmap(7, 5, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val unsupported = Bitmap.createBitmap(7, 5, Bitmap.Config.RGB_565)
        val area = Rect(0, 0, frame.width, frame.height)
        detector.init()
        try {
            try { detector.setScreenBitmap(unsupported); fail("Unsupported bitmap accepted") }
            catch (_: Exception) { }
            detector.setScreenBitmap(frame)
            try {
                try { detector.detectImage(reference, 0, 0, area, 80); fail("Invalid resize accepted") }
                catch (_: Exception) { }
                try { detector.detectImage(unsupported, 7, 5, area, 80); fail("Unsupported bitmap accepted") }
                catch (_: Exception) { }
                detector.detectImage(reference, 7, 5, area, 80)
                assertTrue(detector.detectColor(Color.RED, area, 0).isDetected)
            } finally { detector.releaseScreenBitmap(frame) }
        } finally { detector.close(); frame.recycle(); reference.recycle(); unsupported.recycle() }
    }
}
