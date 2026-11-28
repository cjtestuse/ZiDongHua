package com.xm.zidonghua.settings

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.core.settings.domain.RecordingAccess
import com.xm.zidonghua.diagnostics.DiagnosticExportViewModel
import com.xm.zidonghua.recording.shizuku.RecordingInputFailure
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingController
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingStatus
import dagger.hilt.android.flags.FragmentGetContextFix
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class RecordingSettingsVisibilityTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val adbEnabled = MutableStateFlow(true)
    private val controller = mockk<ShizukuRecordingController>(relaxed = true) {
        every { enabled } returns adbEnabled
        every { status } returns MutableStateFlow(ShizukuRecordingStatus.AUTHORIZED)
        every { failure } returns MutableStateFlow<RecordingInputFailure?>(null)
        every { checkFailures } returns MutableSharedFlow()
    }

    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        app.getSharedPreferences("recording_access", 0).edit().clear().commit()
        mockkStatic(FragmentGetContextFix::class)
        every { FragmentGetContextFix.isFragmentGetContextFixDisabled(any()) } returns false
    }

    @After fun cleanup() {
        unmockkStatic(FragmentGetContextFix::class)
        app.getSharedPreferences("recording_access", 0).edit().clear().commit()
        Dispatchers.resetMain()
    }

    @Test fun `all Shizuku controls stay hidden until recording is enabled and then appear together`() = runTest {
        val access = RecordingAccess(app)
        val model = mockk<SettingsViewModel>(relaxed = true) {
            every { shizukuRecording } returns controller
            every { isEntireScreenCaptureForced } returns flowOf(false)
            every { isInputWorkaroundEnabled } returns flowOf(false)
            every { shouldShowEntireScreenCapture } returns flowOf(true)
            every { shouldShowInputBlockWorkaround } returns flowOf(false)
        }
        val fragment = SettingsFragment().also {
            requireNotNull(SettingsFragment::class.java.superclass).getDeclaredField("injected")
                .apply { isAccessible = true }.set(it, true)
            SettingsFragment::class.java.getDeclaredField("viewModel\$delegate")
                .apply { isAccessible = true }.set(it, lazy { model })
            SettingsFragment::class.java.getDeclaredField("diagnosticsViewModel\$delegate")
                .apply { isAccessible = true }.set(it, lazy { DiagnosticExportViewModel(mockk(relaxed = true)) })
            it.recordingAccess = access
        }
        val host = Robolectric.buildActivity(AppCompatActivity::class.java)
        host.get().setTheme(R.style.AppTheme)
        host.setup().visible()
        try {
            host.get().supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
            runCurrent()
            shadowOf(Looper.getMainLooper()).idle()
            val root = requireNotNull(fragment.view)
            fun assertSectionSpacing() {
                root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, 1080, 2400)
                val sections = root.findViewById<View>(R.id.section_backup).parent as ViewGroup
                val visibleSections = (0 until sections.childCount).map(sections::getChildAt)
                    .filter { it.visibility != View.GONE }
                val gap = (24 * root.resources.displayMetrics.density).toInt()
                visibleSections.zipWithNext().forEach { (previous, next) ->
                    assertEquals("Visible setting sections must share the same gap", gap, next.top - previous.bottom)
                }
            }
            val authorization = root.findViewById<View>(R.id.field_shizuku_authorization)
            val recording = root.findViewById<View>(R.id.field_shizuku_recording)
            assertFalse(authorization.isShown)
            assertFalse(recording.isShown)
            assertTrue(root.findViewById<View>(R.id.field_runtime_compatibility).isShown)
            assertSectionSpacing()
            // A stale programmatic click cannot open the hidden authorization setup either.
            authorization.performClick()
            assertNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
            assertTrue(access.enable())
            runCurrent()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(authorization.isShown)
            assertTrue(recording.isShown)
            assertSectionSpacing()
            assertTrue(adbEnabled.value)
            verify(exactly = 0) { controller.disable() }
            verify(exactly = 0) { controller.requestPermission() }
        } finally { host.pause().stop().destroy() }
    }
}
