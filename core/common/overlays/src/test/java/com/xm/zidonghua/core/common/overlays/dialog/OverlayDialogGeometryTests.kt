package com.xm.zidonghua.core.common.overlays.dialog

import android.content.Context
import android.content.res.Configuration
import android.graphics.Point
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.display.di.DisplayEntryPoint
import com.google.android.material.bottomsheet.BottomSheetDialog
import dagger.hilt.EntryPoints
import io.mockk.*
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],qualifiers="mdpi")
class OverlayDialogGeometryTests {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private var display=DisplayConfig(Point(1600,900),Configuration.ORIENTATION_LANDSCAPE,0,emptyMap())
    private val metrics=mockk<DisplayConfigManager> { every { displayConfig } answers { display } }
    private val sheet=TestDialog()
    class TestDialog:OverlayDialog(com.xm.zidonghua.core.ui.R.style.AppTheme) {
        override fun onCreateView():ViewGroup=FrameLayout(context)
        override fun onDialogCreated(dialog:BottomSheetDialog) {}
        fun decor()=checkNotNull(dialog).window!!.decorView
        fun bottomSheet()=checkNotNull(dialog).findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)!!
        fun windowParams()=checkNotNull(dialog).window!!.attributes
        fun params()=checkNotNull(dialog).findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)!!
            .layoutParams as CoordinatorLayout.LayoutParams
    }
    class TestPages:com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialog(com.xm.zidonghua.core.ui.R.style.AppTheme) {
        override fun inflateMenu(navBarView:com.google.android.material.navigation.NavigationBarView) {
            navBarView.menu.add(0,101,0,"Rules");navBarView.menu.add(0,102,1,"Settings")
        }
        override fun onCreateContent(navItemId:Int)=object:com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialogContent(context.applicationContext) {
            override fun onCreateView(container:ViewGroup):ViewGroup=FrameLayout(container.context)
            override fun onViewCreated()=Unit
        }
        override fun onDialogButtonPressed(buttonType:com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton)=Unit
        fun select(id:Int) { navBarView.selectedItemId=id }
        fun selected()=navBarView.selectedItemId
    }
    @Before fun setup() {
        mockkStatic(EntryPoints::class)
        every { EntryPoints.get(any(),DisplayEntryPoint::class.java) } returns
            mockk { every { displayMetrics() } returns metrics }
    }
    @After fun cleanup() { sheet.destroy();unmockkStatic(EntryPoints::class) }
    @Test fun `landscape uses a bounded full-height sheet aligned to the right`() {
        sheet.create(context)
        assertEquals(560,sheet.params().width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT,sheet.params().height)
        assertEquals(Gravity.END or Gravity.TOP,sheet.params().gravity)
    }
    @Test fun `landscape minimum cannot exceed a narrow display`() {
        display=display.copy(sizePx=Point(300,200));sheet.create(context)
        assertEquals(300,sheet.params().width)
    }
    @Test fun `same orientation resize keeps the entire shown sheet inside the new safe window`() {
        sheet.create(context);sheet.resume()
        display=display.copy(sizePx=Point(800,320),safeDrawingInsets=androidx.core.graphics.Insets.of(0,24,0,24))
        sheet.changeConfiguration()
        assertEquals(800,sheet.windowParams().width)
        assertEquals(272,sheet.windowParams().height)
        assertTrue(sheet.params().width<=800)
        assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED,sheet.lifecycle.currentState)
    }
    @Test fun `resizing or rotating a settings page keeps the selected destination`() {
        val pages=TestPages()
        try {
            pages.create(context);pages.resume();pages.select(102)
            pages.changeConfiguration();assertEquals(102,pages.selected())
            display=display.copy(orientation=Configuration.ORIENTATION_PORTRAIT,sizePx=Point(400,800))
            pages.changeOrientation();assertEquals(102,pages.selected())
        } finally { pages.destroy() }
    }
    @Test fun `portrait tablet sheet is bounded and centered`() {
        display=display.copy(sizePx=Point(900,1600),orientation=Configuration.ORIENTATION_PORTRAIT)
        sheet.create(context)
        assertEquals(600,sheet.params().width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT,sheet.params().height)
        assertEquals(Gravity.TOP or Gravity.CENTER_HORIZONTAL,sheet.params().gravity)
        assertNotEquals(Gravity.END or Gravity.TOP,sheet.params().gravity)
    }
    @Test fun `phone cutout and navigation are excluded from the whole dialog window`() {
        display=display.copy(sizePx=Point(400,900),orientation=Configuration.ORIENTATION_PORTRAIT,
            safeDrawingInsets=androidx.core.graphics.Insets.of(0,100,0,24))
        sheet.create(context)
        assertEquals(100,sheet.windowParams().y)
        assertEquals(776,sheet.windowParams().height)
        assertEquals(400,sheet.params().width)
    }
    @Test fun `shown portrait sheet has a real viewport and remains inside its safe window`() {
        display=display.copy(sizePx=Point(400,900),orientation=Configuration.ORIENTATION_PORTRAIT,
            safeDrawingInsets=androidx.core.graphics.Insets.of(0,100,0,24))
        sheet.create(context)
        sheet.start()
        val decor=sheet.decor()
        decor.measure(android.view.View.MeasureSpec.makeMeasureSpec(400,android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(776,android.view.View.MeasureSpec.EXACTLY))
        decor.layout(0,0,400,776)
        val content=sheet.bottomSheet()
        assertEquals(776,content.height)
        assertEquals(0,content.top)
        assertTrue(content.bottom <= 776)
    }
    @Test fun `landscape side cutout cannot cover the dialog or shift capture coordinates`() {
        display=display.copy(sizePx=Point(900,400),safeDrawingInsets=androidx.core.graphics.Insets.of(80,24,0,24))
        sheet.create(context)
        assertEquals(80,sheet.windowParams().x)
        assertEquals(820,sheet.windowParams().width)
        assertEquals(352,sheet.windowParams().height)
    }

}
