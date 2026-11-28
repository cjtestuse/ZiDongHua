package com.xm.zidonghua.core.detection

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the real JNI implementation. The soak test is explicitly enabled on demand. */
@RunWith(AndroidJUnit4::class)
class ScreenFrameRefreshTests {
    @Test fun aNewFrameReplacesThePreviousScreen() = verifyFrames(0)

    @Test(timeout = 660_000) fun framesContinueUpdatingAfterTenMinutes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("longDetectionRun") == "true")
        verifyFrames(610_000)
    }

    private fun verifyFrames(durationMs: Long) {
        val detector = checkNotNull(NativeDetector.newInstance())
        val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        val area = Rect(0, 0, 120, 120)
        detector.init()
        try {
            val start = SystemClock.elapsedRealtime()
            var updates = 0
            do {
                for (color in listOf(Color.RED, Color.BLUE)) {
                    bitmap.eraseColor(color)
                    detector.setScreenBitmap(bitmap)
                    assertTrue("Frame $updates was not accepted", detector.detectColor(color, area, 0).isDetected)
                    assertFalse(detector.detectColor(if (color == Color.RED) Color.BLUE else Color.RED, area, 0).isDetected)
                    detector.releaseScreenBitmap(bitmap)
                    updates++
                }
                val remaining = durationMs - (SystemClock.elapsedRealtime() - start)
                if (remaining <= 0) break
                Thread.sleep(minOf(10_000L, remaining))
            } while (true)
            assertTrue(updates >= 2)
        } finally {
            detector.close()
            bitmap.recycle()
        }
    }
}
