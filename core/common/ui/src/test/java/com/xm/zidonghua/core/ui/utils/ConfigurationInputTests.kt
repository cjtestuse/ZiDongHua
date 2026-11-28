package com.xm.zidonghua.core.ui.utils

import android.app.Application
import android.text.SpannableString
import android.view.LayoutInflater
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.bindings.dropdown.*
import com.xm.zidonghua.core.ui.bindings.buttons.*
import com.xm.zidonghua.core.ui.databinding.IncludeButtonMultiStateBinding
import com.xm.zidonghua.core.ui.databinding.IncludeButtonTextDualStateBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ConfigurationInputTests {
    @Test
    @Config(sdk = [24, 29])
    fun `button descriptions and tooltips support the minimum Android version`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val binding = IncludeButtonMultiStateBinding.inflate(LayoutInflater.from(context))
        binding.setup(MultiStateButtonConfig(listOf(R.drawable.ic_confirm, R.drawable.ic_cancel), true,
            labels = listOf(R.string.configuration_clear, R.string.configuration_clear)))
        assertEquals(context.getString(R.string.configuration_clear), binding.buttonLeft.contentDescription)

    }

    @Test fun `bounded integers support replacing selection and inserting in the middle`() {
        val f = MinMaxInputFilter(1, 99999)
        assertNull(f.filter("9", 0, 1, SpannableString("123"), 1, 2)) // 193
        assertNull(f.filter("5", 0, 1, SpannableString("99999"), 0, 5)) // select all
        assertNull(f.filter("2", 0, 1, SpannableString("13"), 1, 1)) // 123
        assertEquals("", f.filter("999999", 0, 6, SpannableString("3"), 0, 1))
    }
    @Test fun `clearing numeric values is allowed so the form can explain what is required`() {
        for (f in listOf(MinMaxInputFilter(1, 99), NumberInputFilter(Double::class))) {
            assertNull(f.filter("", 0, 0, SpannableString("12"), 0, 2))
        }
    }
    @Test fun `signed offsets can be entered and corrected without appending the old value`() {
        val f = MinMaxInputFilter(-100, 100)
        assertNull(f.filter("-", 0, 1, SpannableString(""), 0, 0))
        assertNull(f.filter("5", 0, 1, SpannableString("-"), 1, 1))
        assertNull(f.filter("2", 0, 1, SpannableString("-5"), 1, 2))
        assertEquals("", f.filter("101", 0, 3, SpannableString("5"), 0, 1))
    }
    @Test fun `decimal filtering permits intermediate values and respects the source slice`() {
        val f = NumberInputFilter(Double::class)
        assertNull(f.filter(".", 0, 1, SpannableString(""), 0, 0))
        assertNull(f.filter("x0.5y", 1, 4, SpannableString("99"), 0, 2))
        assertEquals("", f.filter("NaN", 0, 3, SpannableString(""), 0, 0))
        assertEquals("", f.filter("Infinity", 0, 8, SpannableString(""), 0, 0))
        val number = NumberInputFilter(Double::class)
        assertNull(number.filter(".", 0, 1, SpannableString("-"), 1, 1))
    }
    @Test fun `switching duration units preserves subsecond and fractional minute values`() {
        for (duration in listOf(1L, 500L, 1001L, 60001L, 3600001L)) {
            for (unit in timeUnitDropdownItems) {
                assertEquals("$duration / $unit", duration, unit.formatDuration(duration).parseDurationMs(unit))
            }
        }
        assertEquals("0.5", TimeUnitDropDownItem.Seconds.formatDuration(500))
        assertEquals(1500L, "1.5".parseDurationMs(TimeUnitDropDownItem.Seconds))
        assertEquals(90000L, "1.5".parseDurationMs(TimeUnitDropDownItem.Minutes))
    }
    @Test fun `duration overflow and incomplete input never become a short valid wait`() {
        for (value in listOf("", ".", "-", "-2", "NaN", "1e99", "1.2.3", Long.MAX_VALUE.toString()))
            assertEquals(value, -1L, value.parseDurationMs(TimeUnitDropDownItem.Hours))
        assertEquals(-1L, Long.MAX_VALUE.toDurationMs(TimeUnitDropDownItem.Seconds))
        assertEquals(1L, "0.0006".parseDurationMs(TimeUnitDropDownItem.Seconds))
    }
    @Test fun `binding saved icon choices does not modify configuration but user clicks do`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val binding = IncludeButtonMultiStateBinding.inflate(LayoutInflater.from(context))
        binding.setup(MultiStateButtonConfig(listOf(R.drawable.ic_confirm, R.drawable.ic_cancel), true))
        val choices = mutableListOf<Int?>()
        binding.setOnCheckedListener { choices += it }
        binding.setChecked(1)
        assertTrue(choices.isEmpty())
        assertTrue(binding.buttonMiddle.isChecked)
        binding.buttonLeft.performClick()
        assertEquals(listOf(0), choices)
        binding.setOnCheckedListener(null)
        binding.buttonMiddle.performClick()
        assertEquals(listOf(0), choices)
    }
    @Test fun `binding all or any conditions is read only and retains user interaction`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val binding = IncludeButtonTextDualStateBinding.inflate(LayoutInflater.from(context))
        binding.setup(DualStateButtonTextConfig("All", "Any", true))
        val choices = mutableListOf<Int?>()
        binding.setOnCheckedListener { choices += it }
        binding.setChecked(1)
        assertTrue(choices.isEmpty())
        binding.buttonLeft.performClick()
        assertEquals(listOf(0), choices)
    }
}
