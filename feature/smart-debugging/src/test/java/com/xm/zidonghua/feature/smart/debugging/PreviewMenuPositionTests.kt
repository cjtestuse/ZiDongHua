package com.xm.zidonghua.feature.smart.debugging

import android.graphics.Point
import android.graphics.Rect
import android.util.Size
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.conditiontry.previewMenuPosition
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class)
class PreviewMenuPositionTests {
    @Test fun `preview avoids selected pixels in portrait and landscape`() {
        for (safe in listOf(Rect(0, 70, 1080, 2300), Rect(70, 0, 2300, 1080))) {
            val roi = Rect(80, 90, 500, 650)
            val menu = Size(300, 500)
            val position = previewMenuPosition(Point(80, 90), menu, safe, roi)
            val bounds = Rect(position.x, position.y, position.x + menu.width, position.y + menu.height)
            assertTrue(safe.contains(bounds))
            assertFalse(Rect.intersects(bounds, roi))
        }
    }
    @Test fun `unobstructed saved position is preserved`() {
        assertEquals(Point(600, 70), previewMenuPosition(Point(600, 70), Size(200, 500),
            Rect(0, 70, 1080, 2300), Rect(50, 100, 200, 300)))
    }
}
