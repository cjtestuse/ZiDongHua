package com.xm.zidonghua.support

import android.app.Application
import android.os.Looper
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ImageView
import android.view.ContextThemeWrapper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.core.settings.domain.RecordingAccess
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.internal.managers.ActivityComponentManager
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class SupportActivityTests {
    private val enabled = MutableStateFlow(false)
    private val access = mockk<RecordingAccess>()
    private lateinit var model: SupportViewModel
    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { access.enabled } returns enabled
        coEvery { access.enable() } returns true
        model = SupportViewModel(access, SavedStateHandle())
        Settings.Global.putFloat(ApplicationProvider.getApplicationContext<Application>().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }
    @After fun cleanup() { model.viewModelScope.cancel(); Dispatchers.resetMain() }

    private fun activity() = Robolectric.buildActivity(SupportActivity::class.java).also {
        val activity = it.get()
        activity.setTheme(R.style.AppTheme)
        val hilt = requireNotNull(SupportActivity::class.java.superclass)
        hilt.getDeclaredField("injected").apply { isAccessible = true }.set(activity, true)
        hilt.getDeclaredField("componentManager").apply { isAccessible = true }.set(activity, mockk<ActivityComponentManager>(relaxed = true))
        SupportActivity::class.java.getDeclaredField("model\$delegate").apply { isAccessible = true }.set(activity, lazy { model })
    }
    private fun View.visibleTexts(): List<String> = if (visibility != View.VISIBLE) emptyList() else when (this) {
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).visibleTexts() }
        is TextView -> listOf(text.toString())
        else -> emptyList()
    }

    @Test fun `reward stays secret until reveal and access changes only on the final explicit button`() {
        val host = activity().setup().visible()
        val page = host.get()
        val root = page.findViewById<View>(R.id.support_content)
        val primary = page.findViewById<View>(R.id.support_primary)
        assertFalse(root.visibleTexts().any { it.contains("录制") })
        primary.performClick()
        assertEquals(SupportStage.WELCOME, model.state.value.stage)
        val confirmation = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(confirmation.isShowing)
        assertFalse(confirmation.window!!.decorView.visibleTexts().any { it.contains("录制") })
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(root.visibleTexts().any { it.contains("录制") })
        assertTrue(root.visibleTexts().any { it.contains("愿意支持，本身就是一份鼓励") })
        primary.performClick()
        assertTrue(root.visibleTexts().any { it == "开启录制" })
        assertFalse(model.state.value.enabled)
        coVerify(exactly = 0) { access.enable() }
        primary.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(model.state.value.enabled)
        assertTrue(root.visibleTexts().any { it.contains("录制功能，已经为你开启") })
        assertNull(shadowOf(page).nextStartedActivity)
        host.pause().stop().destroy()
    }

    @Test fun `leaving the gratitude page never activates recording`() {
        val host = activity().setup().visible()
        host.get().findViewById<View>(R.id.support_primary).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        host.get().onBackPressedDispatcher.onBackPressed()
        assertEquals(SupportStage.WELCOME, model.state.value.stage)
        host.get().onBackPressedDispatcher.onBackPressed()
        assertTrue(host.get().isFinishing)
        coVerify(exactly = 0) { access.enable() }
        host.pause().stop().destroy()
    }

    @Test fun `cancel and back leave the first page available without advancing or activating`() {
        val host = activity().setup().visible()
        val primary = host.get().findViewById<View>(R.id.support_primary)
        primary.performClick()
        val confirmation = ShadowDialog.getLatestDialog() as AlertDialog
        primary.performClick()
        assertSame(confirmation, ShadowDialog.getLatestDialog())
        confirmation.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SupportStage.WELCOME, model.state.value.stage)
        assertTrue(primary.isEnabled)
        assertFalse(host.get().isFinishing)
        primary.performClick()
        host.get().onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(ShadowDialog.getLatestDialog().isShowing)
        assertEquals(SupportStage.WELCOME, model.state.value.stage)
        assertTrue(primary.isEnabled)
        coVerify(exactly = 0) { access.enable() }
        host.pause().stop().destroy()
    }

    @Test fun `recreation retains the confirmation and requires an explicit choice`() {
        val host = activity().setup().visible()
        host.get().findViewById<View>(R.id.support_primary).performClick()
        val saved = Bundle()
        host.pause().stop().saveInstanceState(saved).destroy()
        val recreated = activity().create(saved).start().resume().visible()
        val confirmation = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(confirmation.isShowing)
        assertEquals(SupportStage.WELCOME, model.state.value.stage)
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SupportStage.THANKS, model.state.value.stage)
        coVerify(exactly = 0) { access.enable() }
        recreated.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w840dp-h360dp-land")
    fun `landscape gift keeps its title and primary action visible and aligned with the text column`() {
        val host = activity().setup().visible()
        model.continueJourney(); model.continueJourney()
        shadowOf(Looper.getMainLooper()).idle()
        val root = host.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        root.measure(View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 840, 360)
        val primary = root.findViewById<View>(R.id.support_primary)
        val visible = android.graphics.Rect()
        assertTrue(primary.getGlobalVisibleRect(visible))
        assertEquals(primary.height, visible.height())
        val titlePosition = IntArray(2)
        val buttonPosition = IntArray(2)
        val title = root.findViewById<View>(R.id.support_title)
        title.getLocationOnScreen(titlePosition)
        primary.getLocationOnScreen(buttonPosition)
        assertEquals("Heading, description and action share the same text-column alignment", titlePosition[0], buttonPosition[0])
        assertTrue(title.getGlobalVisibleRect(visible))
        assertEquals("Both title lines remain visible beside the controls", title.height, visible.height())
        val detail = root.findViewById<View>(R.id.support_detail)
        assertTrue(detail.getGlobalVisibleRect(visible))
        assertEquals("Gift capabilities remain readable above the fixed actions", detail.height, visible.height())
        coVerify(exactly = 0) { access.enable() }
        host.pause().stop().destroy()
    }

    @Test fun `all ceremony pages inherit the app blue theme while the heart alone stays red`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val brandView = View(ContextThemeWrapper(app, R.style.AppTheme))
        val primaryColor = MaterialColors.getColor(brandView, androidx.appcompat.R.attr.colorPrimary)
        val surfaceColor = MaterialColors.getColor(brandView, com.google.android.material.R.attr.colorSurface)
        val host = activity().setup().visible()
        val page = host.get()
        val primary = page.findViewById<MaterialButton>(R.id.support_primary)
        val icon = page.findViewById<ImageView>(R.id.support_icon)
        fun assertBrand() {
            assertEquals(primaryColor, MaterialColors.getColor(primary, androidx.appcompat.R.attr.colorPrimary))
            assertEquals(primaryColor, primary.backgroundTintList!!.defaultColor)
            assertEquals(surfaceColor, MaterialColors.getColor(primary, com.google.android.material.R.attr.colorSurface))
        }
        assertBrand()
        assertEquals(page.getColor(R.color.support_heart_red), icon.imageTintList!!.defaultColor)
        model.continueJourney(); assertBrand()
        model.continueJourney(); assertBrand()
        assertEquals(primaryColor, icon.imageTintList!!.defaultColor)
        model.activate(); assertBrand()
        assertEquals(page.getColor(R.color.support_heart_red), icon.imageTintList!!.defaultColor)
        host.pause().stop().destroy()
    }

    @Test fun `first receipt tap closes immediately even while its entrance animation is running`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val host = activity().setup().visible()
        model.continueJourney(); model.continueJourney(); model.activate()
        val primary = host.get().findViewById<View>(R.id.support_primary)
        assertTrue(model.state.value.enabled)
        assertTrue("Receipt must be interactive as soon as it is shown", primary.isEnabled)
        primary.performClick()
        assertTrue(host.get().isFinishing)
        host.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w400dp-h800dp")
    fun `primary keeps its hit target when activation changes the gift into the receipt`() {
        val host = activity().setup().visible()
        val page = host.get()
        val root = page.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        fun layout() {
            root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 400, 800)
        }
        fun primaryBounds(): android.graphics.Rect {
            val bounds = android.graphics.Rect()
            assertTrue(page.findViewById<View>(R.id.support_primary).getGlobalVisibleRect(bounds))
            return bounds
        }
        model.continueJourney(); model.continueJourney(); layout()
        val giftButton = primaryBounds()
        model.activate(); layout()
        assertTrue(model.state.value.enabled)
        assertEquals(giftButton, primaryBounds())
        page.findViewById<View>(R.id.support_primary).performClick()
        assertTrue(page.isFinishing)
        host.pause().stop().destroy()
    }

    @Test fun `returning receipt also closes with one click`() {
        enabled.value = true
        model = SupportViewModel(access, SavedStateHandle())
        val host = activity().setup().visible()
        host.get().findViewById<View>(R.id.support_primary).performClick()
        assertTrue(host.get().isFinishing)
        host.pause().stop().destroy()
    }
}
