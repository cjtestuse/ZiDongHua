package com.xm.zidonghua.core.display

import android.view.Display
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.display.config.append
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.annotation.Config
import java.io.PrintWriter
import java.io.StringWriter

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class DisplayDumpPrivacyTests {
    @Test fun `system display dump never reads or prints user-controlled display names`() {
        val display = mock(Display::class.java)
        `when`(display.name).thenReturn("synthetic owner screen")
        `when`(display.displayId).thenReturn(7)
        `when`(display.rotation).thenReturn(Surface.ROTATION_90)
        val output = StringWriter()
        PrintWriter(output).append("", display).flush()
        assertTrue(output.toString().contains("Display ID: 7"))
        assertTrue(output.toString().contains("ROTATION_90"))
        assertFalse(output.toString().contains("synthetic owner"))
        verify(display, never()).name
    }
}
