package com.xm.zidonghua.core.ui.bindings

import android.view.LayoutInflater
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.bindings.dialogs.setContextTitle
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class EditorContextTitleTests {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)
    private fun binding() = IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(context))

    @Test fun `item name is visible and screen type remains available to accessibility`() {
        val view = binding()
        val name = "A long scenario name to distinguish this editor from another one"
        view.setContextTitle(R.string.product_ui_execution, name)
        assertEquals(name, view.dialogTitle.text.toString())
        assertTrue(view.dialogTitle.contentDescription.toString().contains(name))
        assertTrue(view.dialogTitle.contentDescription.toString().contains(context.getString(R.string.product_ui_execution)))
        assertEquals(1, view.dialogTitle.maxLines)
        assertNotNull(view.dialogTitle.ellipsize)
    }

    @Test fun `missing item name falls back to the screen title`() {
        val view = binding()
        view.setContextTitle(R.string.product_ui_execution, "  ")
        assertEquals(context.getString(R.string.product_ui_execution), view.dialogTitle.text.toString())
    }
}
