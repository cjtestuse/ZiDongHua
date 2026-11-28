/*
 * Copyright (C) 2026 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.core.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.xm.zidonghua.core.detection.data.NumberTestCase
import com.xm.zidonghua.core.detection.data.TestImage
import com.xm.zidonghua.core.detection.utils.extractTestOcrModels
import com.xm.zidonghua.core.detection.utils.loadTestBitmap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class NumberMatcherTests {

    private lateinit var context: Context
    private lateinit var testedDetector: ImageDetector
    private lateinit var screenBitmap: Bitmap

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        testedDetector = NativeDetector.newInstance()
            ?: throw IllegalStateException("Can't instantiate detector for tests")

        testedDetector.init()

        val (detectModelPath, recognitionModels) = context.extractTestOcrModels()
        val modelsLoaded = testedDetector.loadTextDetectionModels(detectModelPath, recognitionModels)
        assertTrue("OCR models failed to load", modelsLoaded)

        screenBitmap = context.loadTestBitmap(TestImage.NumberConditionsScreen)
        testedDetector.setScreenBitmap(screenBitmap)
    }

    @After
    fun tearDown() {
        testedDetector.close()
    }

    @Test
    fun detection_Number_42_Auto() {
        assertNumberDetected(TestImage.NumberConditionsScreen.numberTestCases[0])
    }

    @Test
    fun detection_Number_42dot5_DotDecimal() {
        assertNumberDetected(TestImage.NumberConditionsScreen.numberTestCases[1])
    }

    @Test
    fun detection_Number_42comma5_CommaDecimal() {
        assertNumberDetected(TestImage.NumberConditionsScreen.numberTestCases[2])
    }

    @Test
    fun detection_Number_42dot588_DotDecimal() {
        assertNumberDetected(TestImage.NumberConditionsScreen.numberTestCases[3])
    }

    @Test
    fun detection_Number_42comma588_CommaDecimal() {
        assertNumberDetected(TestImage.NumberConditionsScreen.numberTestCases[4])
    }

    @Test
    fun detection_Number_1dot234dot567comma890_CommaDecimal() {
        assertNumberDetected(TestImage.NumberConditionsScreen.numberTestCases[5])
    }

    @Test
    fun detection_Number_1comma234comma567dot890_DotDecimal() {
        assertNumberDetected(TestImage.NumberConditionsScreen.numberTestCases[6])
    }

    @Test
    fun detection_Number_InternalSign_IsNotDetected() {
        assertRenderedNumber("123-456")
    }

    @Test
    fun detection_Number_MultipleDecimalPoints_IsNotDetected() {
        assertRenderedNumber("42.5.6")
    }

    @Test
    fun detection_Number_Negative_IsDetected() {
        assertRenderedNumber("-42.5", -42.5)
    }

    @Test
    fun detection_Number_FiveDigitDecimal_IsDetected() {
        assertRenderedNumber("12345.67", 12345.67)
    }

    @Test
    fun detection_Number_ScreenSizedArea_IsDetected() {
        val bitmap = Bitmap.createBitmap(1280, 2856, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                drawText("12345.67", 100f, 1750f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; textSize = 64f; typeface = Typeface.MONOSPACE
                })
            }
            testedDetector.setScreenBitmap(bitmap)
            val result = testedDetector.detectNumber(Rect(80, 1650, 500, 1790), 80, NumberFormatType.DOT_DECIMAL)
            assertTrue("Number not detected: $result", result.isDetected)
            assertEquals(12345.67, result.numberDetected!!, DETECTION_NUMBER_DELTA)
        } finally { bitmap.recycle() }
    }

    @Test
    fun detection_Number_IndependentIntegers_AreNotConcatenated() {
        val bitmap = Bitmap.createBitmap(640, 160, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; textSize = 58f; typeface = Typeface.MONOSPACE
                }
                drawText("123", 32f, 100f, paint)
                drawText("456", 210f, 100f, paint)
            }
            testedDetector.setScreenBitmap(bitmap)
            val result = testedDetector.detectNumber(Rect(0, 0, 640, 160), 80, NumberFormatType.AUTO)
            assertTrue(result.isDetected)
            assertTrue("Independent integers were concatenated: $result",
                result.numberDetected == 123.0 || result.numberDetected == 456.0)
        } finally { bitmap.recycle() }
    }

    private fun assertRenderedNumber(text: String, expectedValue: Double? = null) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 48f
            typeface = Typeface.MONOSPACE
        }
        val metrics = paint.fontMetrics
        val bitmap = Bitmap.createBitmap(
            paint.measureText(text).toInt() + 40,
            (-metrics.ascent + metrics.descent).toInt() + 40,
            Bitmap.Config.ARGB_8888,
        )
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                drawText(text, 20f, 20f - metrics.ascent, paint)
            }
            testedDetector.setScreenBitmap(bitmap)
            val result = testedDetector.detectNumber(Rect(0, 0, bitmap.width, bitmap.height), 0, NumberFormatType.AUTO)
            if (expectedValue == null) {
                assertFalse("Invalid numeric text must not be detected: $text, value=${result.numberDetected}", result.isDetected)
            } else {
                assertTrue("Valid signed number must be detected: $text", result.isDetected)
                assertNotNull(result.numberDetected)
                assertEquals(expectedValue, result.numberDetected!!, DETECTION_NUMBER_DELTA)
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun assertNumberDetected(testCase: NumberTestCase) {
        val result = testedDetector.detectNumber(
            detectionArea = testCase.detectionArea,
            threshold = 0,
            numberFormatType = testCase.numberFormatType,
        )

        assertTrue("Number not detected in area ${testCase.detectionArea}", result.isDetected)
        assertNotNull("numberDetected is null for area ${testCase.detectionArea}", result.numberDetected)
        assertEquals(
            "Wrong value detected for area ${testCase.detectionArea}",
            testCase.expectedValue,
            result.numberDetected!!,
            DETECTION_NUMBER_DELTA,
        )
    }

    private companion object {
        const val DETECTION_NUMBER_DELTA = 0.001
    }
}
