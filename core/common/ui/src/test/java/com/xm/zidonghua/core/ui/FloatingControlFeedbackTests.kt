package com.xm.zidonghua.core.ui

import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.ContextThemeWrapper
import android.widget.ImageButton
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[24,29,33])
class FloatingControlFeedbackTests {
    @Test fun `floating controls keep immediate pressed and keyboard focus feedback without a ripple animation`() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext(),R.style.AppTheme)
        val button=ImageButton(context,null,0,R.style.AppTheme_Overlay_FloatingMenu_Buttons)
        assertFalse("Floating controls must not request system click sounds", button.isSoundEffectsEnabled)
        assertFalse(button.background is RippleDrawable)
        assertTrue(button.background is StateListDrawable)
        val idle=button.background.current
        button.isPressed=true
        assertNotSame(idle,button.background.current)
        button.isPressed=false
        assertSame(idle,button.background.current)
        assertTrue(button.background.setState(intArrayOf(android.R.attr.state_enabled,android.R.attr.state_focused)))
        assertNotSame(idle,button.background.current)
    }
}
