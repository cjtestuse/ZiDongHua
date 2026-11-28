package com.xm.zidonghua.core.common.overlays.menu.implementation.common

import android.app.Application
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class OverlayMenuAnimationsTests {
    @Test fun `show restores menu and overlay opacity after a hide animation times out`() {
        val menu = mockk<View>(relaxed = true)
        val child = mockk<View>(relaxed = true)
        val overlay = mockk<ViewGroup>(relaxed = true)
        every { overlay.childCount } returns 1
        every { overlay.getChildAt(0) } returns child
        var menuAlpha = 1f
        var childAlpha = 1f
        every { menu.alpha } answers { menuAlpha }
        every { menu.alpha = any() } answers { menuAlpha = firstArg() }
        every { child.alpha } answers { childAlpha }
        every { child.alpha = any() } answers { childAlpha = firstArg() }
        val timeout = slot<Runnable>()
        every { menu.postDelayed(capture(timeout), any()) } returns true
        val animations = OverlayMenuAnimations()
        var hides = 0
        animations.startHideAnimation(menu, overlay) { hides++ }
        timeout.captured.run()
        assertEquals(1, hides)
        assertEquals(0f, menuAlpha, 0f)
        assertEquals(0f, childAlpha, 0f)
        assertFalse(animations.hideAnimationIsRunning)
        animations.startShowAnimation(menu, overlay) {}
        timeout.captured.run()
        assertEquals(1f, menuAlpha, 0f)
        assertEquals(1f, childAlpha, 0f)
    }

    @Test fun `a cancelled hide cannot hide a menu that has already reopened`() {
        val menu = mockk<View>(relaxed = true)
        val callbacks = mutableListOf<Runnable>()
        every { menu.postDelayed(capture(callbacks), any()) } returns true
        var alpha = 1f
        every { menu.alpha } answers { alpha }
        every { menu.alpha = any() } answers { alpha = firstArg() }
        val animations = OverlayMenuAnimations()
        var hides = 0
        var shows = 0
        animations.startHideAnimation(menu) { hides++ }
        val cancelledHide = callbacks.last()
        animations.startShowAnimation(menu) { shows++ }
        cancelledHide.run()
        assertEquals(0, hides)
        assertTrue(animations.showAnimationIsRunning)
        callbacks.last().run()
        callbacks.last().run()
        assertEquals(1, shows)
        assertEquals(1f, alpha, 0f)
        assertFalse(animations.showAnimationIsRunning)
    }

    @Test fun `destroying an animating menu revokes its completion`() {
        val menu = mockk<View>(relaxed = true)
        val timeout = slot<Runnable>()
        every { menu.postDelayed(capture(timeout), any()) } returns true
        var completions = 0
        val animations = OverlayMenuAnimations()
        animations.startShowAnimation(menu) { completions++ }
        animations.cancel()
        timeout.captured.run()
        assertEquals(0, completions)
        assertFalse(animations.showAnimationIsRunning)
    }
}
