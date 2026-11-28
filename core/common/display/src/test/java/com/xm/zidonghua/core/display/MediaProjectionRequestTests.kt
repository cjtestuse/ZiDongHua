package com.xm.zidonghua.core.display

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.contract.ActivityResultContract
import com.xm.zidonghua.core.display.recorder.MediaProjectionRequest
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class)
class MediaProjectionRequestTests {
    private val caller = mockk<ActivityResultCaller>()
    private val callback = slot<ActivityResultCallback<ActivityResult>>()
    private fun registered(success: (Int, Intent) -> Unit, failure: () -> Unit): MediaProjectionRequest {
        every { caller.registerForActivityResult(any<ActivityResultContract<Intent, ActivityResult>>(), capture(callback)) } returns mockk(relaxed = true)
        return MediaProjectionRequest().also { it.registerForActivityResult(caller, success, failure) }
    }
    @Test fun `restored permission result uses callbacks registered by the new Activity`() {
        var granted = false
        val intent = Intent("synthetic")
        registered({ code, data -> granted = code == Activity.RESULT_OK && data === intent }, { fail("Unexpected denial") })
        // No show call on the recreated Activity: Android restores the existing request.
        callback.captured.onActivityResult(ActivityResult(Activity.RESULT_OK, intent))
        assertTrue(granted)
    }
    @Test fun `restored cancellation releases its caller without requiring another request`() {
        var denied = false
        registered({ _, _ -> fail("Unexpected grant") }, { denied = true })
        callback.captured.onActivityResult(ActivityResult(Activity.RESULT_CANCELED, null))
        assertTrue(denied)
    }
    @Test fun `successful result without a token is treated as a denial`() {
        var denied = false
        registered({ _, _ -> fail("Missing projection token") }, { denied = true })
        callback.captured.onActivityResult(ActivityResult(Activity.RESULT_OK, null))
        assertTrue(denied)
    }
}
