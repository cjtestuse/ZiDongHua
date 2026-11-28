package com.xm.zidonghua.recording.ui

import android.app.Application
import android.graphics.Point
import android.graphics.PointF
import androidx.core.graphics.Insets
import com.xm.zidonghua.core.domain.model.action.SystemAction.Type as SystemActionType
import com.xm.zidonghua.core.ui.views.gesturerecord.RecordedGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RecordingNavigationTests {
    private val size = Point(1080, 2400)
    private val gestures = Insets.of(30, 0, 30, 90)
    private val navigation = Insets.of(0, 0, 0, 70)

    private fun swipe(x: Float, y: Float, endX: Float, endY: Float, duration: Long = 250) =
        RecordedGesture.Swipe(PointF(x, y), PointF(endX, endY), 100, 100 + duration)

    private fun RecordedGesture.action(hold: Long = 0, regions: Insets = gestures) =
        navigationAction(size, regions, navigation, hold, 72f)

    @Test fun `bottom swipe goes home`() {
        assertEquals(SystemActionType.HOME, swipe(540f, 2390f, 550f, 1900f).action())
    }

    @Test fun `bottom swipe with end hold opens recents`() {
        assertEquals(SystemActionType.RECENT_APPS, swipe(540f, 2390f, 540f, 1900f).action(180))
    }

    @Test fun `slow swipe without end hold still goes home`() {
        assertEquals(SystemActionType.HOME, swipe(540f, 2390f, 540f, 1900f, 1500).action(20))
    }

    @Test fun `both inward edge swipes go back`() {
        assertEquals(SystemActionType.BACK, swipe(10f, 1000f, 300f, 1010f).action())
        assertEquals(SystemActionType.BACK, swipe(1070f, 1000f, 800f, 1010f).action())
    }

    @Test fun `app scrolling and swipes outside navigation regions are preserved`() {
        assertNull(swipe(540f, 2200f, 540f, 1000f).action(600))
        assertNull(swipe(100f, 1000f, 500f, 1000f).action())
        assertNull(swipe(540f, 240f, 540f, 1800f).action())
    }

    @Test fun `short outward or vertical edge motion is not back`() {
        assertNull(swipe(10f, 1000f, 40f, 1000f).action())
        assertNull(swipe(10f, 1000f, 0f, 1000f).action())
        assertNull(swipe(10f, 1000f, 100f, 1500f).action())
        assertNull(swipe(1070f, 1000f, 1000f, 1500f).action())
    }

    @Test fun `bottom horizontal or downward motion is not home`() {
        assertNull(swipe(540f, 2390f, 800f, 2300f).action())
        assertNull(swipe(540f, 2320f, 540f, 2390f).action())
        assertNull(swipe(540f, 2390f, 540f, 2350f).action())
    }

    @Test fun `gesture bar taps are not guessed as navigation buttons`() {
        assertNull(RecordedGesture.Click(PointF(540f, 2390f), 100, 180).action())
    }

    @Test fun `three button navigation taps are separated from content taps`() {
        fun tap(x: Float, y: Float) = RecordedGesture.Click(PointF(x, y), 100, 180).action(regions = Insets.of(0, 0, 0, 70))
        assertEquals(SystemActionType.BACK, tap(270f, 2370f))
        assertEquals(SystemActionType.HOME, tap(540f, 2370f))
        assertEquals(SystemActionType.RECENT_APPS, tap(810f, 2370f))
        assertNull(tap(270f, 2200f))
    }

    @Test fun `no navigation insets does not reinterpret gestures`() {
        assertNull(swipe(10f, 1000f, 300f, 1000f).action(regions = Insets.NONE))
        assertNull(swipe(540f, 2390f, 540f, 1900f).action(regions = Insets.NONE))
    }
}
