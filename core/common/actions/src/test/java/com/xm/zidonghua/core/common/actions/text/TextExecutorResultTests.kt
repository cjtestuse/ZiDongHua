package com.xm.zidonghua.core.common.actions.text

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class TextExecutorResultTests {
    private val service = mockk<AccessibilityService>(relaxed = true)
    private val node = mockk<AccessibilityNodeInfo>(relaxed = true)
    init { every { node.isEditable } returns true }
    @Test fun `no input focus returns failure`() {
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns null
        assertFalse(TextExecutor().writeText(service, "Hello", false))
    }
    @Test
    @Config(sdk = [33])
    fun `modern Android refreshes stale focus before writing`() {
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns node
        every { node.isFocused } returns true
        every { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any()) } returns true
        assertTrue(TextExecutor().writeText(service, "Hello", false))
        verifyOrder {
            service.clearCache()
            service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any())
        }
    }
    @Test fun `successful set text reports completion`() {
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns node
        every { node.isFocused } returns true
        every { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any()) } returns true
        assertTrue(TextExecutor().writeText(service, "Hello", false))
    }
    @Test fun `failed write and unavailable paste return failure`() {
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns node
        every { node.isFocused } returns true
        every { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any()) } returns false
        every { service.getSystemService(android.content.Context.CLIPBOARD_SERVICE) } returns null
        assertFalse(TextExecutor().writeText(service, "Hello", false))
    }
    @Test fun `unsupported enter validation is not reported as successful`() {
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns node
        every { node.isFocused } returns true
        every { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any()) } returns true
        assertFalse(TextExecutor().writeText(service, "Hello", true))
    }

    @Test fun `debug panel focus falls back to the visible application editor`() {
        val panel = mockk<AccessibilityNodeInfo>(relaxed = true)
        every { panel.isFocused } returns true
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns panel
        val window = mockk<AccessibilityWindowInfo>(relaxed = true)
        val root = mockk<AccessibilityNodeInfo>(relaxed = true)
        every { window.type } returns AccessibilityWindowInfo.TYPE_APPLICATION
        every { window.root } returns root
        every { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns node
        every { service.windows } returns listOf(window)
        every { node.isFocused } returns true
        every { node.isVisibleToUser } returns true
        every { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, any()) } returns true
        assertTrue(TextExecutor().writeText(service, "Hello", false))
        verify(exactly = 0) { panel.performAction(any(), any()) }
        verify(exactly = 0) { service.getSystemService(android.content.Context.CLIPBOARD_SERVICE) }
    }

    @Test fun `read only focus never receives pasted text`() {
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns node
        every { node.isFocused } returns true
        every { node.isEditable } returns false
        every { service.windows } returns emptyList()
        assertFalse(TextExecutor().writeText(service, "Hello", false))
        verify(exactly = 0) { node.performAction(any(), any()) }
        verify(exactly = 0) { service.getSystemService(android.content.Context.CLIPBOARD_SERVICE) }
    }

    @Test fun `hidden editors and input method windows are not fallback targets`() {
        every { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns null
        val app = mockk<AccessibilityWindowInfo>(relaxed = true)
        val ime = mockk<AccessibilityWindowInfo>(relaxed = true)
        val root = mockk<AccessibilityNodeInfo>(relaxed = true)
        every { app.type } returns AccessibilityWindowInfo.TYPE_APPLICATION
        every { ime.type } returns AccessibilityWindowInfo.TYPE_INPUT_METHOD
        every { app.root } returns root
        every { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } returns node
        every { service.windows } returns listOf(ime, app)
        every { node.isFocused } returns true
        every { node.isVisibleToUser } returns false
        assertFalse(TextExecutor().writeText(service, "Hello", false))
        verify(exactly = 0) { node.performAction(any(), any()) }
        verify(exactly = 0) { ime.root }
    }
}
