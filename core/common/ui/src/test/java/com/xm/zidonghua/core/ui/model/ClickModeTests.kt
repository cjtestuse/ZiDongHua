package com.xm.zidonghua.core.ui.model
import org.junit.Assert.*
import org.junit.Test
class ClickModeTests {
    @Test fun `every preset infers itself and is finite with the intended repeat count`() {
        for (mode in ClickMode.presets) for (duration in listOf(1L,80L,500L,700L)) {
            val values=mode.applyTo(ClickModeValues(duration,7,true,350))
            assertEquals(mode,ClickMode.infer(values)); assertFalse(values.infinite)
            assertEquals(when(mode) { ClickMode.Double->2; ClickMode.Triple->3; else->1 },values.count)
        }
    }
    @Test fun `custom values and delays are preserved until the user chooses a preset`() {
        val values=ClickModeValues(80,7,true,350)
        assertEquals(values,ClickMode.Custom.applyTo(values)); assertEquals(ClickMode.Custom,ClickMode.infer(values))
        assertEquals(ClickMode.Double,ClickMode.infer(values.copy(count=2,infinite=false)))
        assertEquals(ClickMode.Triple,ClickMode.infer(values.copy(count=3,infinite=false)))
    }
}
