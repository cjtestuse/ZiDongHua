package com.xm.zidonghua.core.common.overlays.menu

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Point
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.common.overlays.R
import com.xm.zidonghua.core.common.overlays.di.OverlaysEntryPoint
import com.xm.zidonghua.core.common.overlays.menu.implementation.common.OverlayMenuPositionDataSource
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.display.di.DisplayEntryPoint
import dagger.hilt.EntryPoints
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class OverlayMenuHelpTests {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val windows = mockk<WindowManager>(relaxed = true)
    private var usePlatformWindows = false
    private val context = object : ContextWrapper(app) {
        override fun getSystemService(name: String): Any? =
            if (name == WINDOW_SERVICE && !usePlatformWindows) windows else super.getSystemService(name)
    }
    private lateinit var menu: TestMenu

    private class TestMenu : OverlayMenu() {
        lateinit var root: ViewGroup
        lateinit var panel: LinearLayout
        var invoked = 0
        var helpOpened = 0
        var allowHelp = true
        var alternateName = false
        override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup {
            root = layoutInflater.inflate(R.layout.overlay_position_selection_menu, null) as ViewGroup
            panel = LinearLayout(context).apply {
                addView(TextView(context).apply {
                    id = com.xm.zidonghua.core.ui.R.id.btn_step_edit
                    text = "Edit"
                    setOnClickListener { invoked++ }
                })
            }
            val background = root.findViewById<ViewGroup>(R.id.menu_background)
            val buttons = background.getChildAt(0)
            background.removeView(buttons)
            background.addView(LinearLayout(context).apply { addView(buttons); addView(panel) })
            return root
        }
        override fun onCreateOverlayView(): View = View(context)
        override fun onMenuItemClicked(viewId: Int) { invoked++ }
        override fun onMenuHelpOpening(): Boolean { helpOpened++; return allowHelp }
        override fun menuItemHelp(view: View): MenuItemHelp? = when (view.id) {
            R.id.btn_confirm -> MenuItemHelp(if (alternateName) "Take screenshot" else "Confirm", "Use the selection")
            R.id.btn_cancel -> MenuItemHelp("Cancel", "Return without applying")
            else -> super.menuItemHelp(view)
        }
    }

    @Before fun setup() {
        val positions = mockk<OverlayMenuPositionDataSource>(relaxed = true)
        every { positions.loadMenuPosition(any()) } returns null
        val metrics = mockk<DisplayConfigManager> {
            every { displayConfig } returns DisplayConfig(Point(360, 720), Configuration.ORIENTATION_PORTRAIT, 0, emptyMap())
        }
        mockkStatic(EntryPoints::class)
        every { EntryPoints.get(any(), DisplayEntryPoint::class.java) } returns
            mockk { every { displayMetrics() } returns metrics }
        every { EntryPoints.get(any(), OverlaysEntryPoint::class.java) } returns
            mockk { every { overlayMenuPositionDataSource() } returns positions }
        menu = TestMenu()
        menu.create(context)
        menu.show()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
    }

    @After fun teardown() {
        menu.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        unmockkStatic(EntryPoints::class)
    }

    private fun helpButton(): View = menu.root.findViewById(R.id.btn_menu_help)
    private fun openHelp(): AlertDialog {
        usePlatformWindows = true
        try { helpButton().performClick() } finally { usePlatformWindows = false }
        return ShadowDialog.getLatestDialog() as AlertDialog
    }
    private fun text(view: View): List<String> = buildList {
        if (view is TextView && view.visibility == View.VISIBLE) add(view.text.toString())
        if (view is ViewGroup) repeat(view.childCount) { addAll(text(view.getChildAt(it))) }
    }

    @Test fun `every menu receives help before its drag handle with an accessible touch target`() {
        val items = menu.root.findViewById<ViewGroup>(R.id.menu_items)
        assertEquals(R.id.btn_menu_help, items.getChildAt(items.childCount - 2).id)
        assertEquals(R.id.btn_move, items.getChildAt(items.childCount - 1).id)
        val button = helpButton()
        assertEquals(menu.context.getString(R.string.overlay_menu_help_title), button.contentDescription)
        assertTrue(button.minimumWidth >= 48)
        assertTrue(button.minimumHeight >= 48)
    }

    @Test fun `help follows visible order excludes hidden panels and never includes itself`() {
        menu.panel.visibility = View.GONE
        menu.root.findViewById<View>(R.id.btn_cancel).visibility = View.GONE
        val ids = menu.menuHelpItems().map { it.first.id }
        assertEquals(listOf(R.id.btn_confirm, R.id.btn_hide_overlay, R.id.btn_move), ids)
        menu.panel.visibility = View.VISIBLE
        assertTrue(menu.menuHelpItems().any { it.first.id == com.xm.zidonghua.core.ui.R.id.btn_step_edit })
    }

    @Test fun `opening and dismissing help invokes no menu action and does not close the menu`() {
        val dialog = openHelp()
        assertTrue(dialog.isShowing)
        assertEquals(1, menu.helpOpened)
        assertEquals(0, menu.invoked)
        assertTrue(text(dialog.window!!.decorView).contains("Confirm"))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertEquals(0, menu.invoked)
        assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, menu.lifecycle.currentState)
    }

    @Test fun `descriptions and availability are rebuilt each time instead of caching old states`() {
        openHelp().dismiss()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        menu.alternateName = true
        menu.root.findViewById<View>(R.id.btn_confirm).isEnabled = false
        val dialog = openHelp()
        val strings = text(dialog.window!!.decorView)
        assertTrue(strings.contains("Take screenshot"))
        assertFalse(strings.contains("Confirm"))
        assertTrue(strings.contains(menu.context.getString(R.string.overlay_menu_help_unavailable)))
        dialog.dismiss()
    }

    @Test fun `help cannot open twice and is dismissed when its owner stops or rotates`() {
        val first = openHelp()
        helpButton().performClick()
        assertEquals(1, menu.helpOpened)
        menu.changeOrientation()
        assertFalse(first.isShowing)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        val second = openHelp()
        menu.stop()
        assertFalse(second.isShowing)
    }

    @Test fun `a recorder can pause capture before help is built or reject help during replay`() {
        menu.allowHelp = false
        val previous = ShadowDialog.getLatestDialog()
        helpButton().performClick()
        assertEquals(1, menu.helpOpened)
        assertSame(previous, ShadowDialog.getLatestDialog())
        assertEquals(0, menu.invoked)
    }

    @Test fun `show hide description tracks the actual overlay state`() {
        val hide = menu.root.findViewById<View>(R.id.btn_hide_overlay)
        assertEquals(menu.context.getString(R.string.menu_help_hide_name), menu.menuHelpItems().single { it.first === hide }.second.name)
        hide.performClick()
        assertEquals(menu.context.getString(R.string.menu_help_show_name), menu.menuHelpItems().single { it.first === hide }.second.name)
        assertEquals(menu.context.getString(R.string.menu_help_show_name), hide.contentDescription)
    }
}
