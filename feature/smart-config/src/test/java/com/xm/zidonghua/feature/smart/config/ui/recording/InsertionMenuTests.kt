package com.xm.zidonghua.feature.smart.config.ui.recording

import org.junit.Assert.*
import org.junit.Test

class InsertionMenuTests {
    @Test fun `hidden recording leaves direct insertion copy and deletion available`() {
        val calls = mutableListOf<Pair<Int, Boolean>>()
        val menu = insertionMenuActions({ 2 }, { index, record -> calls += index to record }, {}, {}, recordingEnabled = false)
        assertEquals(4, menu.size)
        assertFalse(menu.any { it.title == com.xm.zidonghua.feature.smart.config.R.string.record_before || it.title == com.xm.zidonghua.feature.smart.config.R.string.record_after })
        menu.take(2).forEach { it.onClick() }
        assertEquals(listOf(2 to false, 3 to false), calls)
    }
    @Test fun `each command directly inserts before or after the selected item`() {
        val selected = mutableListOf<Pair<Int, Boolean>>()
        for (index in listOf(0, 2, 8)) {
            val menu = insertionMenuActions({ index }, { position, record -> selected += position to record }, {})
            menu.take(4).forEach { it.onClick() }
            assertEquals(listOf(index to false, index + 1 to false, index to true, index + 1 to true), selected)
            selected.clear()
        }
    }

    @Test fun `selection resolves current order rather than the order when the menu opened`() {
        var index: Int? = 4
        val positions = mutableListOf<Int>()
        val menu = insertionMenuActions({ index }, { p, _ -> positions += p }, {})
        index = 0
        menu[0].onClick(); menu[3].onClick()
        assertEquals(listOf(0, 1), positions)
    }

    @Test fun `removed items cannot insert or delete another item`() {
        var index: Int? = 1
        var inserts = 0; var deletes = 0
        val menu = insertionMenuActions({ index }, { _, _ -> inserts++ }, { deletes++ })
        index = null
        menu.forEach { it.onClick() }
        index = -1
        menu.forEach { it.onClick() }
        assertEquals(0, inserts); assertEquals(0, deletes)
    }

    @Test fun `delete is separate from insertion and invokes only deletion`() {
        var deleted = 0
        val menu = insertionMenuActions({ 0 }, { _, _ -> fail("Unexpected insertion") }, { deleted++ })
        assertEquals(0, deleted)
        assertTrue(menu.last().destructive)
        menu.last().onClick()
        assertEquals(1, deleted)
    }
}
