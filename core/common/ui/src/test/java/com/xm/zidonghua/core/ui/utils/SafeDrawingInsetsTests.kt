package com.xm.zidonghua.core.ui.utils

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [31], application = Application::class)
class SafeDrawingInsetsTests {
    private fun insets(left: Int = 0, top: Int = 72, bottom: Int = 24, ime: Int = 0) = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(left, top, 0, bottom))
        .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), Insets.of(left, top, 0, bottom))
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, ime)).build()

    @Test fun `keyboard closes and repeated dispatch restores original spacing without accumulating`() {
        val view = View(ApplicationProvider.getApplicationContext<Application>()).apply { setPadding(8, 12, 16, 20) }
        view.applySafeDrawingInsets(includeIme = true)
        repeat(3) { ViewCompat.dispatchApplyWindowInsets(view, insets(ime = 320)) }
        assertEquals(84, view.paddingTop)
        assertEquals(340, view.paddingBottom)
        ViewCompat.dispatchApplyWindowInsets(view, insets())
        assertEquals(44, view.paddingBottom)
        ViewCompat.dispatchApplyWindowInsets(view, insets(left = 80, top = 24))
        assertEquals(88, view.paddingLeft)
        assertEquals(36, view.paddingTop)
    }

    @Test fun `overlay HUD avoids a side cutout without moving its full-screen touch surface`() {
        val root = FrameLayout(ApplicationProvider.getApplicationContext<Application>())
        val capture = View(root.context)
        val hud = View(root.context).apply { layoutParams = FrameLayout.LayoutParams(-1, -2).apply { setMargins(16, 12, 16, 0) } }
        root.addView(capture); root.addView(hud)
        hud.applySafeDrawingMargins { Insets.NONE }
        repeat(2) { ViewCompat.dispatchApplyWindowInsets(hud, insets(left = 80)) }
        val margin = hud.layoutParams as FrameLayout.LayoutParams
        assertEquals(96, margin.leftMargin)
        assertEquals(84, margin.topMargin)
        assertEquals(24, margin.bottomMargin)
        assertEquals(0, capture.paddingLeft)
        assertEquals(0, root.paddingTop)
    }

    @Test fun `overlay HUD reserves system bars even when reported invisible`() {
        val hud = View(ApplicationProvider.getApplicationContext<Application>()).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -2)
        }
        hud.applySafeDrawingMargins { Insets.NONE }
        val hiddenBars = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.NONE)
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 156, 0, 72))
            .setVisible(WindowInsetsCompat.Type.systemBars(), false)
            .build()
        ViewCompat.dispatchApplyWindowInsets(hud, hiddenBars)
        val margin = hud.layoutParams as FrameLayout.LayoutParams
        assertEquals(156, margin.topMargin)
        assertEquals(72, margin.bottomMargin)
    }
    @Test fun `overlay HUD uses display insets when its window omits all system bars`() {
        var displayInsets = Insets.of(0, 156, 0, 72)
        val hud = View(ApplicationProvider.getApplicationContext<Application>()).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -2).apply { setMargins(8, 12, 8, 0) }
        }
        hud.applySafeDrawingMargins { displayInsets }
        val omitted = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.NONE)
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), Insets.NONE).build()
        repeat(3) { ViewCompat.dispatchApplyWindowInsets(hud, omitted) }
        val margin = hud.layoutParams as FrameLayout.LayoutParams
        assertEquals(168, margin.topMargin)
        assertEquals(72, margin.bottomMargin)
        displayInsets = Insets.of(96, 24, 96, 72)
        ViewCompat.dispatchApplyWindowInsets(hud, omitted)
        assertEquals(104, margin.leftMargin)
        assertEquals(36, margin.topMargin)
        assertEquals(104, margin.rightMargin)
    }

}
