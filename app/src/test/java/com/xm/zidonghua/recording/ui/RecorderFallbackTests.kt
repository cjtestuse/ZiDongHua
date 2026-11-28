package com.xm.zidonghua.recording.ui

import android.app.Application
import android.graphics.Point
import android.view.LayoutInflater
import androidx.appcompat.view.ContextThemeWrapper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.recording.RecordingDraft
import com.xm.zidonghua.databinding.OverlayRecorderMenuBinding
import com.xm.zidonghua.databinding.OverlayRecorderSurfaceBinding
import com.xm.zidonghua.recording.di.RecordingCaptureEntryPoint
import com.xm.zidonghua.recording.domain.RecordingInput
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingController
import io.mockk.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, qualifiers = "w360dp-h720dp-mdpi")
class RecorderFallbackTests {
    @Before fun displayDependencies() {
        mockkStatic(dagger.hilt.EntryPoints::class)
        val display = mockk<DisplayConfigManager>(relaxed = true) {
            every { displayConfig } returns DisplayConfig(Point(360, 720), 1, 0, emptyMap())
        }
        val entry = mockk<com.xm.zidonghua.core.display.di.DisplayEntryPoint> {
            every { displayMetrics() } returns display
        }
        every { dagger.hilt.EntryPoints.get(any<android.content.Context>(), com.xm.zidonghua.core.display.di.DisplayEntryPoint::class.java) } returns entry
    }
    @After fun cleanup() { unmockkAll() }
    private class Fixture {
        val input = mockk<RecordingInput>(relaxed = true) { every { start(any(), any()) } returns true }
        val controller = mockk<ShizukuRecordingController>(relaxed = true) { every { enabled } returns MutableStateFlow(true) }
        val unavailable = slot<() -> Unit>()
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val menu = RecorderMenu(mockk<RecordingDraft>(relaxed = true)).apply { context = this@Fixture.context }
        val surface = OverlayRecorderSurfaceBinding.inflate(LayoutInflater.from(context))
        val lifecycle = BaseOverlay::class.java.getDeclaredField("lifecycleRegistry").apply { isAccessible = true }.get(menu) as LifecycleRegistry

        init {
            val entry = mockk<RecordingCaptureEntryPoint> {
                every { recordingInput() } returns input
                every { shizukuRecordingController() } returns controller
            }
            val display = mockk<DisplayConfigManager> {
                every { displayConfig } returns DisplayConfig(Point(360, 720), 1, 0, emptyMap())
            }
            RecorderMenu::class.java.getDeclaredField("entryPoint\$delegate").apply { isAccessible = true }.set(menu, lazy { entry })
            BaseOverlay::class.java.getDeclaredField("displayConfigManager\$delegate").apply { isAccessible = true }.set(menu, lazy { display })
            set("viewBinding", OverlayRecorderMenuBinding.inflate(LayoutInflater.from(context)))
            set("surfaceBinding", surface)
            every { controller.start(any(), any(), any(), any(), any(), any(), capture(unavailable)) } just Runs
            lifecycle.currentState = Lifecycle.State.STARTED
        }

        fun set(name: String, value: Any) = RecorderMenu::class.java.getDeclaredField(name).apply { isAccessible = true }.set(menu, value)
        fun get(name: String): Any = requireNotNull(RecorderMenu::class.java.getDeclaredField(name).apply { isAccessible = true }.get(menu))
        fun start() = RecorderMenu::class.java.getDeclaredMethod("startInputCapture").apply { isAccessible = true }.invoke(menu)
        fun stop() = RecorderMenu::class.java.getDeclaredMethod("stopInputCapture").apply { isAccessible = true }.invoke(menu)
    }

    @Test fun `unavailable shizuku during overlay resume starts ordinary capture immediately`() {
        val f = Fixture()
        every { f.controller.start(any(), any(), any(), any(), any(), any(), any()) } answers { lastArg<() -> Unit>().invoke() }
        f.start()
        verify(exactly = 1) { f.input.start(f.menu, any()) }
        assertEquals("READY", f.get("recorderState").toString())
        assertEquals(false, f.get("passiveRecording"))
        assertTrue(f.surface.gestureRecordView.previewEnabled)
        assertNotEquals(f.context.getString(R.string.recording_shizuku_starting), f.surface.textInstruction.text.toString())
    }

    @Test fun `late shizuku failure cannot restart capture after overlay stops`() {
        val f = Fixture()
        f.start()
        f.lifecycle.currentState = Lifecycle.State.CREATED
        f.unavailable.captured()
        verify(exactly = 0) { f.input.start(any(), any()) }
    }

    @Test fun `late shizuku failure cannot restart capture after user pauses`() {
        val f = Fixture()
        f.start()
        (f.get("recordingSession") as RecordingSession).pause()
        f.unavailable.captured()
        verify(exactly = 0) { f.input.start(any(), any()) }
    }

    @Test fun `stopped capture ignores failure even while lifecycle remains started`() {
        val f = Fixture()
        f.start()
        f.stop()
        f.unavailable.captured()
        verify(exactly = 0) { f.input.start(any(), any()) }
    }

    @Test fun `previous attempt cannot replace a newer capture session`() {
        val f = Fixture()
        f.start()
        val oldFailure = f.unavailable.captured
        f.stop()
        f.start()
        oldFailure()
        verify(exactly = 0) { f.input.start(any(), any()) }
        f.unavailable.captured()
        verify(exactly = 1) { f.input.start(f.menu, any()) }
    }
}
