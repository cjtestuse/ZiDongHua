package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.content.Context
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConfirmationDialog
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteConditionsWithAssociatedActionsDialog
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showDeleteEventWithAssociatedActionsDialog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class DeletionConfirmationTests {
    private val context: Context get() = ContextThemeWrapper(
        ApplicationProvider.getApplicationContext<Application>(), R.style.ScenarioConfigTheme)

    @Test fun `deleting requires confirmation and cancel preserves the item`() {
        verifyConfirmation(R.string.warning_dialog_message_delete) { showDeleteConfirmationDialog(it) }
    }

    @Test fun `rule deletion keeps the associated actions warning in the same confirmation`() {
        verifyConfirmation(R.string.warning_dialog_message_event_delete_associated_action) {
            showDeleteEventWithAssociatedActionsDialog(it)
        }
    }

    @Test fun `condition deletion keeps the associated actions warning in the same confirmation`() {
        verifyConfirmation(R.string.warning_dialog_message_condition_delete_associated_action) {
            showDeleteConditionsWithAssociatedActionsDialog(it)
        }
    }

    private fun verifyConfirmation(message: Int, show: Context.(() -> Unit) -> Unit) {
        val ctx = context
        var deleted = 0
        fun open(): AlertDialog {
            show(ctx) { deleted++ }
            return (ShadowDialog.getLatestDialog() as AlertDialog).also { dialog ->
                assertEquals(0, deleted)
                assertEquals(ctx.getString(message), dialog.findViewById<TextView>(android.R.id.message)?.text)
                assertEquals(ctx.getString(R.string.toolbar_delete), dialog.getButton(AlertDialog.BUTTON_POSITIVE).text)
            }
        }
        open().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, deleted)
        open().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, deleted)
    }
}
