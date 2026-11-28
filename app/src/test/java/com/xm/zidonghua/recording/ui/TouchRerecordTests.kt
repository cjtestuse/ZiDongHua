package com.xm.zidonghua.recording.ui

import android.app.Application
import android.graphics.Point
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager
import com.xm.zidonghua.core.common.overlays.menu.OverlayMenu
import com.xm.zidonghua.core.domain.model.action.Touch
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.action.flow.FlowActionDialog
import com.xm.zidonghua.feature.smart.config.ui.action.touch.TouchGestureEditor
import com.xm.zidonghua.feature.smart.config.ui.recording.RecordingEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.recording.RecordingUi
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, qualifiers = "w360dp-h720dp-mdpi")
class TouchRerecordTests {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
    @Before fun enableRecording() { kotlinx.coroutines.runBlocking { com.xm.zidonghua.core.settings.domain.RecordingAccess(context).enable() } }
    @After fun clearActivation() { context.getSharedPreferences("recording_access", android.content.Context.MODE_PRIVATE).edit().clear().commit() }
    private fun gesture(x: Float = 30f) = TouchGesture(listOf(TouchStroke(0,
        listOf(TouchPoint(0, x, 50f), TouchPoint(100, x + 20, 60f)))))
    private val original = Touch(Identifier(databaseId = 12), Identifier(databaseId = 7), "Keep my name",
        priority = 4, repeatCount = 3, repeatDelayMs = 500, gesture = gesture())
    @Suppress("UNCHECKED_CAST") private fun <T> field(obj: Any, name: String): T =
        obj.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(obj) as T
    private class Fixture(val dialog: FlowActionDialog, val root: View, val overlays: OverlayManager,
        val recording: RecordingUi, val recorded: io.mockk.CapturingSlot<(TouchGesture) -> Unit>)
    private fun editor(): Fixture {
        val edition = mockk<EditionRepository>(relaxed = true)
        every { edition.editionState.getEditedAction<Touch>() } returns original
        val recorded = slot<(TouchGesture) -> Unit>()
        val recording = mockk<RecordingUi> {
            every { touchRecorder(capture(recorded)) } returns mockk<OverlayMenu>(relaxed = true)
        }
        val entry = mockk<RecordingEntryPoint> {
            every { editionRepository() } returns edition
            every { recordingUi() } returns recording
        }
        val overlays = mockk<OverlayManager>(relaxed = true)
        val dialog = FlowActionDialog(mockk(relaxed = true)).apply { context = this@TouchRerecordTests.context }
        FlowActionDialog::class.java.getDeclaredField("entry\$delegate").apply { isAccessible = true }.set(dialog, lazy { entry })
        BaseOverlay::class.java.getDeclaredField("overlayManager\$delegate").apply { isAccessible = true }.set(dialog, lazy { overlays })
        val display = mockk<com.xm.zidonghua.core.display.config.DisplayConfigManager> {
            every { displayConfig } returns com.xm.zidonghua.core.display.config.DisplayConfig(Point(360, 720), 1, 0, emptyMap())
        }
        BaseOverlay::class.java.getDeclaredField("displayConfigManager\$delegate").apply { isAccessible = true }.set(dialog, lazy { display })
        val root = FlowActionDialog::class.java.getDeclaredMethod("onCreateView").apply { isAccessible = true }.invoke(dialog) as View
        val lifecycle = BaseOverlay::class.java.getDeclaredField("lifecycleRegistry").apply { isAccessible = true }.get(dialog) as androidx.lifecycle.LifecycleRegistry
        lifecycle.currentState = androidx.lifecycle.Lifecycle.State.RESUMED
        return Fixture(dialog, root, overlays, recording, recorded)
    }
    private fun Fixture.record() = root.findViewById<View>(R.id.btn_touch_rerecord).performClick()

    @Test fun `hidden rerecording preserves imported gesture editing and preview`() {
        clearActivation()
        val f = editor()
        assertNull(f.root.findViewById<View>(R.id.btn_touch_rerecord))
        assertNotNull(f.root.findViewById<View>(R.id.btn_touch_advanced))
        assertEquals(original, field<Touch>(f.dialog, "draft"))
        verify(exactly = 0) { f.recording.touchRecorder(any()) }
    }

    @Test fun `cancelled rerecord leaves name repeat settings and gesture untouched`() {
        val f = editor(); f.record()
        verify(exactly = 1) { f.recording.touchRecorder(any()) }
        verify(exactly = 1) { f.overlays.navigateTo(any(), any(), true) }
        assertEquals(original, field<Touch>(f.dialog, "draft"))
    }
    @Test fun `successful rerecord preserves metadata and calibrates only the replacement gesture`() {
        val f = editor(); f.record(); f.recorded.captured(gesture(80f))
        assertEquals(original.copy(gesture = gesture(80f), referenceWidth = 360, referenceHeight = 720), field<Touch>(f.dialog, "draft"))
        assertEquals(original, field<Touch>(f.dialog, "original"))
    }
    @Test fun `rapid repeat taps open a single recorder`() {
        val f = editor(); f.record(); f.record()
        verify(exactly = 1) { f.recording.touchRecorder(any()) }
        verify(exactly = 1) { f.overlays.navigateTo(any(), any(), any()) }
    }
    @Test fun `old advanced edits cannot alter a successfully rerecorded gesture`() {
        val f = editor()
        val old = field<TouchGestureEditor>(f.dialog, "touchEditor")
        field<com.google.android.material.textfield.TextInputEditText>(old, "dx").setText("100")
        f.record(); f.recorded.captured(gesture(90f))
        old.flushPending()
        assertEquals(gesture(90f), field<Touch>(f.dialog, "draft").gesture)
    }
}
