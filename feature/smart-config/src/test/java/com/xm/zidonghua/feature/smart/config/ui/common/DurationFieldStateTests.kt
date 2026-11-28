package com.xm.zidonghua.feature.smart.config.ui.common

import com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem
import org.junit.Assert.*
import org.junit.Test

class DurationFieldStateTests {
    @Test fun `switching unit retains typed digits and changes the intended duration`() {
        val state = DurationFieldState(30_000)
        assertEquals("30", state.text)
        state.unit = TimeUnitDropDownItem.Minutes
        assertEquals("30", state.text)
        assertEquals(1_800_000L, state.value())
        state.unit = TimeUnitDropDownItem.Milliseconds
        assertEquals("30", state.text)
        assertEquals(30L, state.value())
    }
    @Test fun `invalid drafts remain editable without silently clipping overflow or clearing input`() {
        val state = DurationFieldState("999999999999999999999999", TimeUnitDropDownItem.Hours)
        assertEquals(-1L, state.value())
        assertEquals("999999999999999999999999", state.text)
        state.text = ""
        assertEquals(-1L, state.value())
        state.text = "0.25"; state.unit = TimeUnitDropDownItem.Seconds
        assertEquals(250L, state.value())
    }
}
