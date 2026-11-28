package com.xm.zidonghua.core.common.overlays.menu

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Point
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import androidx.core.graphics.Insets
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
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class OverlayMenuGeometryTests {
    private val app=ApplicationProvider.getApplicationContext<Context>()
    private val windows=mockk<WindowManager>(relaxed=true)
    private val positions=mockk<OverlayMenuPositionDataSource>(relaxed=true)
    private var config=DisplayConfig(Point(360,720),Configuration.ORIENTATION_PORTRAIT,0,emptyMap())
    private val metrics=mockk<DisplayConfigManager> { every { displayConfig } answers { config } }
    private val context=object:ContextWrapper(app) {
        override fun getSystemService(name:String):Any? = if(name==WINDOW_SERVICE) windows else super.getSystemService(name)
    }
    private lateinit var menu:TestMenu
    private lateinit var host:Activity
    private var lastParams=WindowManager.LayoutParams()

    class TestMenu:OverlayMenu() {
        var nestedTransitions = false
        lateinit var root:FrameLayout
        lateinit var buttons:LinearLayout
        lateinit var preview:View
        override fun onCreateMenu(layoutInflater:LayoutInflater):ViewGroup {
            root=OverlayMenuLayout(context)
            val background=LinearLayout(context).apply { id=R.id.menu_background;orientation=LinearLayout.HORIZONTAL }
            buttons=LinearLayout(context).apply { id=R.id.menu_items }
            if (nestedTransitions) {
                root.layoutTransition=android.animation.LayoutTransition()
                background.layoutTransition=android.animation.LayoutTransition()
                buttons.layoutTransition=android.animation.LayoutTransition()
            }
            repeat(6) { buttons.addView(View(context),LinearLayout.LayoutParams(48,48)) }
            preview=View(context).apply { visibility=View.GONE }
            background.addView(buttons,LinearLayout.LayoutParams(-2,-2))
            background.addView(preview,LinearLayout.LayoutParams(144,500))
            root.addView(background,FrameLayout.LayoutParams(-2,-2))
            return root
        }
        override fun onMenuItemClicked(viewId:Int) {}
        fun refresh()=refreshMenuWindowSize()
        fun collapse()=setMenuItemsVisibility((0..3).associate { buttons.getChildAt(it) to false },helpVisible=false)
        fun observeButton(view:View)=observeMenuTouch(view)
        lateinit var compactRoot:FrameLayout
        fun prepareRunning():Boolean {
            compactRoot=FrameLayout(context)
            val controls=LinearLayout(context).apply { id=R.id.menu_items }
            repeat(2) { controls.addView(View(context),LinearLayout.LayoutParams(48,48)) }
            compactRoot.addView(controls,FrameLayout.LayoutParams(-2,-2))
            return prepareCompactMenu(compactRoot,controls.getChildAt(1))
        }
        fun running(value:Boolean)=setCompactMenuMode(value)
    }

    @Test fun rootMenuInflatesWithMaterialColorsFromAnUnthemedServiceContext() {
        val rootMenu = object : OverlayMenu() {
            // Exercise the real context creation without attaching another window.
            override fun onCreate() = Unit
            override fun onCreateMenu(layoutInflater: LayoutInflater): ViewGroup = error("Not attached")
            override fun onMenuItemClicked(viewId: Int) = Unit
        }
        rootMenu.create(android.view.ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_Light_DarkActionBar))
        for (layout in listOf(R.layout.overlay_menu_back_to_previous, R.layout.overlay_position_selection_menu)) {
            LayoutInflater.from(rootMenu.context).inflate(layout, FrameLayout(rootMenu.context), false)
        }
    }

    @Test fun `menu touch diagnostics do not consume a normal button tap`() {
        start()
        val button = menu.buttons.getChildAt(0)
        var clicks = 0
        button.setOnClickListener { clicks++ }
        menu.observeButton(button)
        val down = android.view.MotionEvent.obtain(100,100,android.view.MotionEvent.ACTION_DOWN,24f,24f,0)
        val up = android.view.MotionEvent.obtain(100,120,android.view.MotionEvent.ACTION_UP,24f,24f,0)
        try {
            assertTrue(button.dispatchTouchEvent(down))
            assertTrue(button.dispatchTouchEvent(up))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1,clicks)
        } finally { down.recycle();up.recycle() }
    }

    @Test fun `same orientation resize clamps the menu without saving to the opposite orientation`() {
        start()
        io.mockk.clearMocks(positions,answers=false)
        config=config.copy(sizePx=Point(320,600))
        menu.changeConfiguration()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1100))
        assertTrue(lastParams.x>=0 && lastParams.x<320)
        assertTrue(lastParams.y>=0 && lastParams.y<600)
        verify(exactly=0) { positions.saveMenuPosition(any(),any()) }
    }

    @Before fun setup() {
        mockkStatic(EntryPoints::class)
        every { EntryPoints.get(any(),DisplayEntryPoint::class.java) } returns
            mockk { every { displayMetrics() } returns metrics }
        every { EntryPoints.get(any(),OverlaysEntryPoint::class.java) } returns
            mockk { every { overlayMenuPositionDataSource() } returns positions }
        every { positions.loadMenuPosition(any()) } returns null
        host=Robolectric.buildActivity(Activity::class.java).setup().get()
        every { windows.addView(any(),any()) } answers {
            val view=firstArg<View>()
            host.setContentView(view,ViewGroup.LayoutParams(-2,-2))
            view.measure(0,0);view.layout(0,0,view.measuredWidth,view.measuredHeight)
            view.viewTreeObserver.dispatchOnGlobalLayout()
            lastParams=WindowManager.LayoutParams().apply { copyFrom(secondArg()) }
        }
        every { windows.updateViewLayout(any(),any()) } answers {
            lastParams=WindowManager.LayoutParams().apply { copyFrom(secondArg()) }
        }
        menu=TestMenu()
    }
    @After fun cleanup() { menu.destroy();host.finish();unmockkStatic(EntryPoints::class) }
    private fun start() {
        menu.create(context);menu.start()
        menu.root.measure(0,0);menu.root.layout(0,0,menu.root.measuredWidth,menu.root.measuredHeight)
        menu.root.viewTreeObserver.dispatchOnGlobalLayout()
        menu.refresh();shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun `portrait starts with vertical buttons anchored at the reference origin`() {
        start()
        assertEquals(LinearLayout.VERTICAL,menu.buttons.orientation)
        assertEquals(0,lastParams.x);assertEquals(0,lastParams.y)
        assertEquals(48,lastParams.width);assertEquals(336,lastParams.height)
    }
    @Test fun `collapsing buttons has one resize and no competing ancestor transitions`() {
        menu.nestedTransitions=true
        start()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1100))
        clearMocks(windows,answers=false)
        assertNull(menu.root.layoutTransition)
        assertNull((menu.buttons.parent as ViewGroup).layoutTransition)
        assertNotNull(menu.buttons.layoutTransition)
        menu.collapse()
        verify(exactly=1) { windows.updateViewLayout(any(),any()) }
        assertEquals(96,lastParams.height)
    }
    @Test fun `rotation uses the horizontal measurement rather than stale portrait bounds`() {
        every { positions.loadMenuPosition(Configuration.ORIENTATION_PORTRAIT) } returns Point(312,432)
        every { positions.loadMenuPosition(Configuration.ORIENTATION_LANDSCAPE) } returns Point(672,300)
        start();config=config.copy(sizePx=Point(720,360),orientation=Configuration.ORIENTATION_LANDSCAPE)
        menu.changeOrientation()
        assertEquals(LinearLayout.HORIZONTAL,menu.buttons.orientation)
        assertEquals(336,lastParams.width);assertEquals(48,lastParams.height)
        assertEquals(384,lastParams.x);assertEquals(300,lastParams.y)
    }

    @Test fun `execution reuses fixed surfaces and only the active controls receive input`() {
        start(); assertTrue(menu.prepareRunning())
        val geometry=mutableMapOf<View,Pair<Int,Int>>()
        val parameters=mutableMapOf<View,WindowManager.LayoutParams>()
        every { windows.updateViewLayout(any(),any()) } answers {
            val view=firstArg<View>(); val value=secondArg<WindowManager.LayoutParams>()
            geometry.putIfAbsent(view,value.width to value.height)?.let { assertEquals(it,value.width to value.height) }
            parameters[view]=WindowManager.LayoutParams().apply { copyFrom(value) }
        }
        repeat(5) {
            assertTrue(menu.running(true))
            assertEquals(0f,parameters[menu.root]!!.alpha)
            assertEquals(1f,parameters[menu.compactRoot]!!.alpha)
            assertTrue(parameters[menu.root]!!.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
            assertEquals(0,parameters[menu.compactRoot]!!.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            assertTrue((menu.root as OverlayMenuLayout).isContentDrawingPaused)
            assertTrue(menu.running(false))
            assertEquals(1f,parameters[menu.root]!!.alpha)
            assertEquals(0f,parameters[menu.compactRoot]!!.alpha)
            assertFalse((menu.root as OverlayMenuLayout).isContentDrawingPaused)
        }
    }
    @Test fun `adding a taller preview reclamps both axes and removing it recomputes the window`() {
        every { positions.loadMenuPosition(any()) } returns Point(312,432)
        start();menu.preview.visibility=View.VISIBLE;menu.refresh();shadowOf(Looper.getMainLooper()).idle()
        assertEquals(192,lastParams.width);assertEquals(500,lastParams.height)
        assertEquals(168,lastParams.x);assertEquals(220,lastParams.y)
        menu.preview.visibility=View.GONE;menu.refresh();shadowOf(Looper.getMainLooper()).idle()
        assertEquals(48,lastParams.width);assertEquals(336,lastParams.height)
    }
    @Test fun `zero coordinate positions are restored across both rotations`() {
        every { positions.loadMenuPosition(Configuration.ORIENTATION_PORTRAIT) } returns Point(0,42)
        every { positions.loadMenuPosition(Configuration.ORIENTATION_LANDSCAPE) } returns Point(84,0)
        start();assertEquals(0,lastParams.x);assertEquals(42,lastParams.y)
        config=config.copy(sizePx=Point(720,360),orientation=Configuration.ORIENTATION_LANDSCAPE)
        menu.changeOrientation();assertEquals(84,lastParams.x);assertEquals(0,lastParams.y)
        config=config.copy(sizePx=Point(360,720),orientation=Configuration.ORIENTATION_PORTRAIT)
        menu.changeOrientation();assertEquals(0,lastParams.x);assertEquals(42,lastParams.y)
    }
    @Test fun `landscape docks at the top without a permanently reserved status bar`() {
        config=config.copy(sizePx=Point(720,360),orientation=Configuration.ORIENTATION_LANDSCAPE,
            safeDrawingInsets=Insets.of(24,70,16,28))
        every { positions.loadMenuPosition(any()) } returns Point(-200,-200)
        start()
        assertEquals(24,lastParams.x)
        assertEquals(0,lastParams.y)
    }
    @Test fun `portrait retains the safe top and a landscape physical cutout remains protected`() {
        config=config.copy(safeDrawingInsets=Insets.of(0,70,0,28))
        start();assertEquals(70,lastParams.y)
        config=config.copy(sizePx=Point(720,360),orientation=Configuration.ORIENTATION_LANDSCAPE,
            safeInsetTopPx=18)
        menu.changeOrientation();assertEquals(18,lastParams.y)
    }
    @Test @Config(sdk=[31]) fun `modern menu window uses physical coordinates without a second inset offset`() {
        config=config.copy(sizePx=Point(720,360),orientation=Configuration.ORIENTATION_LANDSCAPE,
            safeDrawingInsets=Insets.of(24,70,16,28))
        start()
        assertEquals(0,lastParams.fitInsetsTypes)
        assertEquals(0,lastParams.y)
    }
    @Test fun `opening a child during show animation revokes delayed parent resume`() {
        menu.create(context); menu.start(); menu.resume()
        assertTrue(menu.resumeOnceShown)
        menu.pause()
        assertFalse(menu.resumeOnceShown)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1100))
        assertEquals(androidx.lifecycle.Lifecycle.State.STARTED,menu.lifecycle.currentState)
    }

    @Test fun `hiding a menu during show animation cannot resurrect it above a child`() {
        menu.create(context); menu.start(); menu.resume()
        assertTrue(menu.resumeOnceShown)
        menu.stop()
        assertFalse(menu.resumeOnceShown)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1100))
        assertEquals(androidx.lifecycle.Lifecycle.State.CREATED,menu.lifecycle.currentState)
        assertEquals(View.GONE,menu.root.visibility)
    }

}
