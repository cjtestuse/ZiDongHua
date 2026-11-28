package com.xm.zidonghua.feature.smart.config.ui.common

import android.app.Application
import android.content.res.Configuration
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.textfield.TextInputLayout
import com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem
import com.xm.zidonghua.feature.smart.config.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29], application=Application::class)
class DurationFieldValidationTests {
    @Test fun `Chinese invalid duration displays readable bounds and preserves the raw input`() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val configuration=Configuration(app.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        val context=ContextThemeWrapper(app.createConfigurationContext(configuration),R.style.ScenarioConfigTheme)
        val state=DurationFieldState("30",TimeUnitDropDownItem.Hours)
        val view=durationField(context,R.string.config_wait_limit,state,1L..86_400_000L,{ fail("Building a form must not change its draft") },{})
        val value=view.getChildAt(0) as TextInputLayout
        assertEquals("30",value.editText!!.text.toString())
        assertNotNull(value.error)
        assertTrue(value.error.toString().contains("1"))
        assertTrue(value.error.toString().contains("24"))
        assertFalse(value.error.toString().contains("0.000000"))
    }
}
