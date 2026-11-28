package com.xm.zidonghua.core.common.overlays.menu.implementation.common

import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class OverlayMenuResizeControllerTests {
    @Test fun updatingAContainerWithoutLayoutTransitionsNeverLocksItsButtons() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        buttons.addView(View(context), LinearLayout.LayoutParams(48, 48))
        val sizes = mutableListOf<Size>()
        val controller = OverlayMenuResizeController(buttons, buttons, Size(48, 96), sizes::add)
        controller.animateLayoutChanges { buttons.addView(View(context), LinearLayout.LayoutParams(48, 48)) }
        assertFalse(controller.isAnimating)
        assertEquals(Size(48, 96), sizes.last())
    }

    @Test fun changesWithoutAnAnimationCallbackHaveABoundedCompletion() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val buttons = LinearLayout(context).apply { layoutTransition = android.animation.LayoutTransition() }
        buttons.addView(View(context), LinearLayout.LayoutParams(48, 48))
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activity.setContentView(buttons)
        val controller = OverlayMenuResizeController(buttons, buttons, Size(48, 96)) {}
        controller.animateLayoutChanges { }
        assertTrue(controller.isAnimating)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertFalse(controller.isAnimating)
    }

    @Test fun previewPanelIsMeasuredEvenWhenTallerThanButtons() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val background = FrameLayout(context)
        val content = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val buttons = LinearLayout(context)
        val preview = View(context)
        content.addView(buttons, LinearLayout.LayoutParams(48, 96))
        content.addView(preview, LinearLayout.LayoutParams(320, 180))
        background.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val controller = OverlayMenuResizeController(background, buttons, Size(368, 288)) {}

        assertEquals(Size(368, 180), controller.measureMenuSize())
        preview.visibility = View.GONE
        assertEquals(Size(48, 96), controller.measureMenuSize())
    }

    @Test fun hiddenButtonsDoNotKeepTheOldLaidOutHeight() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val first = View(context)
        val second = View(context)
        buttons.addView(first, LinearLayout.LayoutParams(48, 48))
        buttons.addView(second, LinearLayout.LayoutParams(48, 48))
        val controller = OverlayMenuResizeController(buttons, buttons, Size(48, 96)) {}
        assertEquals(Size(48, 96), controller.measureMenuSize())
        buttons.layout(0, 0, 48, 96)
        second.visibility = View.GONE
        assertEquals(Size(48, 48), controller.measureMenuSize())
    }
}
