package com.xm.zidonghua.core.detection

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xm.zidonghua.core.detection.utils.extractTestOcrModels
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real JNI/OpenCV/OCR coverage, without substituting a mocked detector. */
@RunWith(AndroidJUnit4::class)
class ColorAndTextMatcherTests {
    private lateinit var detector: ImageDetector
    private val bitmaps = mutableListOf<Bitmap>()

    @Before fun setUp() {
        detector = checkNotNull(NativeDetector.newInstance())
        detector.init()
    }

    @After fun tearDown() {
        detector.close()
        bitmaps.forEach(Bitmap::recycle)
    }

    private fun colorScreen(color: Int): Bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        .also { it.eraseColor(color); bitmaps += it; detector.setScreenBitmap(it) }

    @Test fun exactColorAndReportedPosition() {
        val color = Color.rgb(31, 129, 223)
        colorScreen(color)
        val result = detector.detectColor(color, Rect(20, 40, 100, 120), 0)
        assertTrue(result.isDetected)
        assertEquals(Point(60, 80), result.position)
        assertEquals(Point(80, 80), result.size)
    }

    @Test fun wrongColorDoesNotReusePreviousSuccess() {
        colorScreen(Color.RED)
        val area = Rect(0, 0, 300, 200)
        assertTrue(detector.detectColor(Color.RED, area, 0).isDetected)
        assertFalse(detector.detectColor(Color.BLUE, area, 0).isDetected)
    }

    @Test fun colorToleranceAndAverageAreApplied() {
        val bitmap = colorScreen(Color.BLACK)
        Canvas(bitmap).drawRect(150f, 0f, 300f, 200f, Paint().apply { color = Color.WHITE })
        detector.setScreenBitmap(bitmap)
        val area = Rect(0, 0, 300, 200)
        assertTrue(detector.detectColor(Color.rgb(128, 128, 128), area, 1).isDetected)
        assertFalse(detector.detectColor(Color.BLACK, area, 1).isDetected)
    }

    @Test fun emptyAndOutOfBoundsColorAreasAreRejected() {
        colorScreen(Color.RED)
        for (area in listOf(Rect(), Rect(-1, 0, 100, 100), Rect(0, 0, 301, 200)))
            assertFalse("Invalid color area: $area", detector.detectColor(Color.RED, area, 100).isDetected)
    }

    private fun textScreen(secondLine: Boolean = false, wideGap: Boolean = false): Rect {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val (detect, recognize) = context.extractTestOcrModels()
        assertTrue(detector.loadTextDetectionModels(detect, recognize))
        val bitmap = Bitmap.createBitmap(if (wideGap) 1100 else 640, if (secondLine) 300 else 160, Bitmap.Config.ARGB_8888)
        bitmaps += bitmap
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = 58f; typeface = Typeface.MONOSPACE
            }
            drawText("HELLO", 32f, 100f, paint)
            drawText("WORLD", if (secondLine) 32f else if (wideGap) 800f else 242f,
                if (secondLine) 240f else 100f, paint)
        }
        detector.setScreenBitmap(bitmap)
        return Rect(0, 0, bitmap.width, bitmap.height)
    }

    @Test fun exactTextAndSubstringAreDetected() {
        val area = textScreen()
        assertTrue(detector.detectText("HELLO WORLD", "latin", area, 95).isDetected)
        assertTrue(detector.detectText("WORLD", "latin", area, 95).isDetected)
    }

    @Test fun unrelatedTextDoesNotReusePreviousSuccess() {
        val area = textScreen()
        assertTrue(detector.detectText("HELLO", "latin", area, 95).isDetected)
        assertFalse(detector.detectText("ZXQ999", "latin", area, 95).isDetected)
    }

    @Test fun reversedWordOrderIsNotDetected() {
        val area = textScreen()
        assertFalse(detector.detectText("WORLD HELLO", "latin", area, 95).isDetected)
    }

    @Test fun separateRowsAreNotJoinedIntoAPhrase() {
        val area = textScreen(secondLine = true)
        assertTrue(detector.detectText("HELLO", "latin", area, 95).isDetected)
        assertTrue(detector.detectText("WORLD", "latin", area, 95).isDetected)
        assertFalse(detector.detectText("HELLO WORLD", "latin", area, 95).isDetected)
    }

    @Test fun distantColumnsAreNotJoinedIntoAPhrase() {
        val area = textScreen(wideGap = true)
        assertTrue(detector.detectText("HELLO", "latin", area, 95).isDetected)
        assertTrue(detector.detectText("WORLD", "latin", area, 95).isDetected)
        assertFalse(detector.detectText("HELLO WORLD", "latin", area, 95).isDetected)
    }

    @Test fun emptyAndOutOfBoundsTextAreasAreRejected() {
        textScreen()
        for (area in listOf(Rect(), Rect(-1, 0, 100, 100), Rect(0, 0, 641, 160)))
            assertFalse("Invalid text area: $area", detector.detectText("HELLO", "latin", area, 95).isDetected)
    }
}
