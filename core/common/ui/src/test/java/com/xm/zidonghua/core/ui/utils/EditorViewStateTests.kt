package com.xm.zidonghua.core.ui.utils

import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.EditText
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputBinding
import com.xm.zidonghua.core.ui.bindings.fields.setNumericValue
import com.xm.zidonghua.core.ui.bindings.fields.setTextValue
import com.xm.zidonghua.core.ui.bindings.fields.setText
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class EditorViewStateTests {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)
    @Test fun `save lock restores initially disabled fields and snapshots unfinished input`() {
        val group = LinearLayout(context); val one = EditText(context); val two = EditText(context)
        one.setText("-"); two.isEnabled = false; group.addView(one); group.addView(two)
        assertEquals(listOf("-", ""), group.editableTextSnapshot())
        val lock = EditorInteractionLock(); lock.lock(group, one)
        assertFalse(one.isEnabled); assertFalse(two.isEnabled)
        lock.unlock(); assertTrue(one.isEnabled); assertFalse(two.isEnabled)
    }
    @Test fun `binding a text field preserves keyboard privacy flags and keeps the form visible in landscape`() {
        val binding = IncludeFieldTextInputBinding.inflate(LayoutInflater.from(context))
        binding.textField.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_NEXT
        binding.setText("5", android.text.InputType.TYPE_CLASS_NUMBER)
        val flags = binding.textField.imeOptions
        assertTrue(flags and EditorInfo.IME_FLAG_NO_FULLSCREEN != 0)
        assertTrue(flags and EditorInfo.IME_FLAG_NO_EXTRACT_UI != 0)
        assertTrue(flags and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertEquals(EditorInfo.IME_ACTION_DONE, flags and EditorInfo.IME_MASK_ACTION)
    }
    @Test fun `paired numeric and text fields keep landscape keyboard and privacy options after every update`() {
        val binding = com.xm.zidonghua.core.ui.databinding.IncludeFieldTextInputWithCheckboxBinding.inflate(LayoutInflater.from(context))
        binding.textField.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_NEXT
        binding.setNumericValue("7")
        binding.setTextValue("Message", force = true)
        binding.setNumericValue("3", force = true)
        val flags = binding.textField.imeOptions
        assertTrue(flags and EditorInfo.IME_FLAG_NO_FULLSCREEN != 0)
        assertTrue(flags and EditorInfo.IME_FLAG_NO_EXTRACT_UI != 0)
        assertTrue(flags and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertEquals(EditorInfo.IME_ACTION_DONE, flags and EditorInfo.IME_MASK_ACTION)
    }

}
