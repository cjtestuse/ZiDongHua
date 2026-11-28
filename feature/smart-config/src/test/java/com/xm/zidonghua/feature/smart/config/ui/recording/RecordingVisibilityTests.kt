package com.xm.zidonghua.feature.smart.config.ui.recording

import android.app.Application
import android.content.Context
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.settings.domain.RecordingAccess
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeChoice
import com.xm.zidonghua.feature.smart.config.ui.action.selection.ActionTypeSelectionDialog
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RecordingVisibilityTests {
    private val context get() = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
    @Before fun setup() { context.getSharedPreferences("recording_access", Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun cleanup() = setup()
    private fun choices(): List<*> {
        val dialog = ActionTypeSelectionDialog(listOf(ActionTypeChoice.Touch, ActionTypeChoice.Click, ActionTypeChoice.WaitCondition), {})
        dialog.context = context
        return ActionTypeSelectionDialog::class.java.getDeclaredMethod("choicesForDisplay").apply { isAccessible = true }.invoke(dialog) as List<*>
    }
    @Test fun `recorded gesture creation appears only after activation while ordinary choices remain`() = runBlocking {
        assertEquals(listOf(ActionTypeChoice.Click, ActionTypeChoice.WaitCondition), choices())
        assertTrue(RecordingAccess(context).enable())
        assertEquals(listOf(ActionTypeChoice.Click, ActionTypeChoice.Touch, ActionTypeChoice.WaitCondition), choices())
    }
    @Test fun `a stale record request is rejected before obtaining or mutating any editing repository`() {
        val overlay = mockk<BaseOverlay>(relaxed = true)
        every { overlay.context } returns context
        // A plain Application has no Hilt entry point; reaching draft creation would fail this test.
        overlay.openInsertion(rules = true, index = 0, record = true)
        assertFalse(RecordingAccess.isEnabled(context))
    }
}
