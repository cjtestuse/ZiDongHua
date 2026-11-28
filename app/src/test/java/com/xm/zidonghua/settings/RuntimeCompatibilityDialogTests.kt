package com.xm.zidonghua.settings

import android.app.Application
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.xm.zidonghua.R
import com.xm.zidonghua.databinding.FragmentSettingsBinding
import com.xm.zidonghua.core.common.quality.ui.RuntimeCompatibilityDialog
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class RuntimeCompatibilityDialogTests {
    private lateinit var host: ActivityController<AppCompatActivity>

    @Before fun setup() {
        host = Robolectric.buildActivity(AppCompatActivity::class.java)
        host.get().setTheme(R.style.AppTheme)
        host.setup().visible()
    }
    @After fun cleanup() { host.pause().stop().destroy() }

    @Test fun `help is on demand and repeated taps open only one dialog`() {
        val manager = host.get().supportFragmentManager
        assertNull(manager.findFragmentByTag(RuntimeCompatibilityDialog.TAG))
        RuntimeCompatibilityDialog.show(manager)
        RuntimeCompatibilityDialog.show(manager)
        assertEquals(1, manager.fragments.filterIsInstance<RuntimeCompatibilityDialog>().size)
        val dialog = (manager.findFragmentByTag(RuntimeCompatibilityDialog.TAG) as RuntimeCompatibilityDialog).requireDialog() as AlertDialog
        val body = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
        for (section in listOf("1. 检查无障碍服务", "2. 检查后台运行限制", "3. 检查屏幕捕获", "4. 保留诊断信息"))
            assertTrue(body.contains(section))
        assertTrue(body.contains("无法确定具体原因"))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(manager.findFragmentByTag(RuntimeCompatibilityDialog.TAG))
    }

    @Test fun `help entry stays available when device-specific workarounds are hidden`() {
        val context = ContextThemeWrapper(host.get(), R.style.AppTheme)
        val binding = FragmentSettingsBinding.inflate(LayoutInflater.from(context))
        val fragment = SettingsFragment()
        SettingsFragment::class.java.getDeclaredField("_viewBinding").apply { isAccessible = true }.set(fragment, binding)
        for (method in listOf("updateForceEntireScreenVisibility", "updateInputBlockWorkaroundVisibility"))
            SettingsFragment::class.java.getDeclaredMethod(method, Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(fragment, false)
        assertEquals(View.VISIBLE, binding.sectionRuntime.visibility)
        assertEquals(View.VISIBLE, binding.fieldRuntimeCompatibility.root.visibility)
        assertSame(binding.fieldRuntimeCompatibility.root, binding.sectionRuntime.findViewById<View>(R.id.field_runtime_compatibility))
        assertEquals(View.GONE, binding.dividerForceEntireScreen.visibility)
        assertEquals(View.GONE, binding.dividerInputBlockWorkaround.visibility)
    }

    @Test fun `manually opened help survives recreation without duplicates`() {
        RuntimeCompatibilityDialog.show(host.get().supportFragmentManager)
        host.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        val manager = host.get().supportFragmentManager
        assertEquals(1, manager.fragments.filterIsInstance<RuntimeCompatibilityDialog>().size)
        assertTrue((manager.findFragmentByTag(RuntimeCompatibilityDialog.TAG) as RuntimeCompatibilityDialog).requireDialog().isShowing)
    }
}
