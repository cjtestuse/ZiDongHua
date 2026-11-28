package com.xm.zidonghua.feature.backup.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29])
class BackupDialogButtonsTests {
    private fun state(done: Boolean, cancel: Boolean, picking: Boolean=false) = BackupDialogUiState(
        if (picking) View.VISIBLE else View.GONE, View.GONE, View.VISIBLE, View.GONE, View.GONE, done, cancel)
    @Test fun `backup actions follow selecting running completed and failed states`() {
        val controller=Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme)
        val activity=controller.setup().visible().get()
        val dialog=MaterialAlertDialogBuilder(activity).setPositiveButton(android.R.string.ok,null)
            .setNegativeButton(android.R.string.cancel,null).create()
        try {
            dialog.show()
            val positive=dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val negative=dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            dialog.renderBackupButtons(state(false,true,true))
            assertEquals(View.GONE,positive.visibility);assertEquals(View.VISIBLE,negative.visibility)
            assertEquals(activity.getString(android.R.string.cancel),negative.text.toString())
            dialog.renderBackupButtons(state(false,false))
            assertEquals(View.GONE,positive.visibility);assertEquals(View.GONE,negative.visibility)
            dialog.renderBackupButtons(state(true,false))
            assertTrue(positive.isEnabled);assertEquals(View.VISIBLE,positive.visibility)
            assertEquals(activity.getString(com.xm.zidonghua.feature.backup.R.string.backup_done),positive.text.toString())
            assertEquals(View.GONE,negative.visibility)
            dialog.renderBackupButtons(state(false,true))
            assertEquals(View.GONE,positive.visibility);assertTrue(negative.isEnabled)
            assertEquals(activity.getString(com.xm.zidonghua.feature.backup.R.string.backup_close),negative.text.toString())
        } finally { dialog.dismiss();controller.pause().stop().destroy() }
    }
}
