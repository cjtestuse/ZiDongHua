package com.xm.zidonghua.core.base.extensions

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
@LooperMode(LooperMode.Mode.PAUSED)
class SensitiveClipboardTests {
    private val clipboard = ApplicationProvider.getApplicationContext<Context>()
        .getSystemService(ClipboardManager::class.java)
    private fun advance(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test fun `manual diagnostic copies retain content but hide sensitive previews`() {
        val clip = sensitiveTextClip("Diagnostics", "TEST_PRIVATE_PAYLOAD")
        assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals("TEST_PRIVATE_PAYLOAD", clip.getItemAt(0).text.toString())
        assertEquals("Diagnostics", clip.description.label.toString())
    }

    @Test fun `successful paste remains available to async editor then expires`() {
        assertTrue(clipboard.withTemporaryText("TEST_PRIVATE_PAYLOAD") {
            assertEquals("TEST_PRIVATE_PAYLOAD", clipboard.primaryClip!!.getItemAt(0).text.toString())
            assertTrue(clipboard.primaryClipDescription!!.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
            true
        })
        advance(14)
        assertTrue(clipboard.hasPrimaryClip())
        advance(1)
        assertFalse(clipboard.hasPrimaryClip())
    }

    @Test fun `cleanup preserves text the user copied after automation`() {
        clipboard.withTemporaryText("AUTOMATION") { true }
        clipboard.setPrimaryClip(ClipData.newPlainText("User copy", "USER_TEXT"))
        advance(15)
        assertEquals("USER_TEXT", clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun `earlier cleanup cannot clear a newer paste with identical text`() {
        clipboard.withTemporaryText("SAME_TEXT") { true }
        advance(10)
        clipboard.withTemporaryText("SAME_TEXT") { true }
        advance(5)
        assertTrue(clipboard.hasPrimaryClip())
        advance(10)
        assertFalse(clipboard.hasPrimaryClip())
    }

    @Test fun `rejected paste clears its temporary payload immediately`() {
        assertFalse(clipboard.withTemporaryText("REJECTED_TEXT") { false })
        assertFalse(clipboard.hasPrimaryClip())
    }

    @Test fun `throwing editor clears its payload and preserves original failure`() {
        val failure = IllegalStateException("Editor disappeared")
        try {
            clipboard.withTemporaryText("FAILED_TEXT") { throw failure }
            fail("Failure was swallowed")
        } catch (actual: IllegalStateException) { assertSame(failure, actual) }
        assertFalse(clipboard.hasPrimaryClip())
    }

    @Test @Config(sdk = [27]) fun `older Android replaces expired payload with empty text`() {
        clipboard.withTemporaryText("OLD_ANDROID_TEXT") { true }
        advance(15)
        assertEquals("", clipboard.primaryClip!!.getItemAt(0).text.toString())
    }
}
