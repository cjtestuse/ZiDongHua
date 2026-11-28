package com.xm.zidonghua.legal

import android.app.Application
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.R
import com.xm.zidonghua.scenarios.ScenarioActivity
import com.xm.zidonghua.scenarios.viewmodel.ScenarioViewModel
import dagger.hilt.android.internal.managers.ActivityComponentManager
import io.mockk.mockk
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN-w320dp-h640dp-mdpi")
class StartupConsentTests {
    private val context: Application get() = ApplicationProvider.getApplicationContext()
    private val store: ConsentStore get() = ConsentStore(context)

    @Before fun clearConsent() {
        context.getSharedPreferences(ConsentStore.PREFERENCES_NAME, 0).edit().clear().commit()
    }

    @Test fun `first launch blocks list creation and back cannot silently accept`() {
        val controller = activity().setup()
        val dialog = consentDialog()
        assertTrue(dialog.isShowing)
        assertNull(controller.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        assertTrue(dialog.isShowing)
        assertFalse(store.hasAcceptedCurrentVersion())
        controller.pause().stop().destroy()
    }

    @Test fun `reject exits without consent and next launch asks again`() {
        val controller = activity().setup()
        consentDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(controller.get().isFinishing)
        assertFalse(store.hasAcceptedCurrentVersion())
        controller.pause().stop().destroy()
        val next = activity().setup()
        assertTrue(consentDialog().isShowing)
        assertNull(next.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
        next.pause().stop().destroy()
    }

    @Test fun `only explicit acceptance opens the list and survives a fresh activity`() {
        val controller = activity().setup()
        consentDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(store.hasAcceptedCurrentVersion())
        assertNotNull(controller.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
        controller.pause().stop().destroy()
        val next = activity().setup()
        assertNotNull(next.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
        assertFalse(consentDialog().isShowing)
        next.pause().stop().destroy()
    }

    @Test fun `reading either document does not accept or create the list`() {
        val controller = activity().setup()
        val dialog = consentDialog()
        for ((buttonId, document) in listOf(
            R.id.read_user_agreement to LegalDocument.USER_AGREEMENT,
            R.id.read_privacy_policy to LegalDocument.PRIVACY_POLICY,
        )) {
            dialog.findViewById<View>(buttonId)!!.performClick()
            val intent = shadowOf(controller.get()).nextStartedActivity
            assertEquals(LegalDocumentActivity::class.java.name, intent.component!!.className)
            val reader = Robolectric.buildActivity(LegalDocumentActivity::class.java, intent).setup()
            assertEquals(context.getText(document.body).toString(),
                reader.get().findViewById<android.widget.TextView>(R.id.document_body).text.toString())
            assertEquals(context.getString(R.string.legal_document_revision, ConsentStore.CURRENT_VERSION),
                reader.get().findViewById<android.widget.TextView>(R.id.document_revision).text.toString())
            assertFalse(reader.get().findViewById<android.widget.TextView>(R.id.document_body).text.contains("\\n"))
            reader.get().onSupportNavigateUp()
            assertTrue(reader.get().isFinishing)
            reader.pause().stop().destroy()
            assertFalse(store.hasAcceptedCurrentVersion())
            assertNull(controller.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
            assertTrue(dialog.isShowing)
        }
        controller.pause().stop().destroy()
    }

    @Test fun `recreating the blocked activity keeps consent pending and a single dialog`() {
        val controller = activity().setup()
        val firstDialog = consentDialog()
        val state = Bundle()
        controller.pause().stop().saveInstanceState(state).destroy()
        assertFalse(firstDialog.isShowing)
        val next = activity().create(state).start().resume().visible()
        assertTrue(consentDialog().isShowing)
        assertFalse(store.hasAcceptedCurrentVersion())
        assertNull(next.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
        next.pause().stop().destroy()
    }

    @Test fun `an older document version does not bypass the current notice`() {
        for (version in listOf("1.0", "1.1", "1.2", "1.3", "1.4", "1.5", "1.6", "1.7", "1.8")) {
            context.getSharedPreferences(ConsentStore.PREFERENCES_NAME, 0).edit()
                .putString(ConsentStore.KEY_ACCEPTED_VERSION, version).commit()
            val controller = activity().setup()
            assertFalse(store.hasAcceptedCurrentVersion())
            assertTrue(consentDialog().isShowing)
            controller.pause().stop().destroy()
        }
    }

    @Test fun `a saved home screen cannot restore its list when consent is no longer current`() {
        store.acceptCurrentVersion()
        val controller = activity().setup()
        assertNotNull(controller.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
        val state = Bundle()
        controller.pause().stop().saveInstanceState(state).destroy()
        clearConsent()
        val next = activity().create(state).start().resume().visible()
        assertTrue(consentDialog().isShowing)
        assertNull(next.get().supportFragmentManager.findFragmentByTag("ScenarioList"))
        next.pause().stop().destroy()
    }

    @Test fun `an invalid document request closes without exposing another screen`() {
        val controller = Robolectric.buildActivity(LegalDocumentActivity::class.java).create()
        assertTrue(controller.get().isFinishing)
        assertFalse(store.hasAcceptedCurrentVersion())
        controller.destroy()
    }

    @Test fun `open source notices are bundled and readable without accepting startup consent`() {
        val intent = android.content.Intent(context, LegalDocumentActivity::class.java)
            .putExtra("legal_document", LegalDocument.OPEN_SOURCE.name)
        val reader = Robolectric.buildActivity(LegalDocumentActivity::class.java, intent).setup()
        val text = reader.get().findViewById<android.widget.TextView>(R.id.document_body).text.toString()
        assertEquals(context.getString(R.string.legal_open_source), reader.get().supportActionBar?.title)
        assertTrue(text.contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(text.contains("RikkaW"))
        assertTrue(text.contains("Tencent"))
        assertTrue(text.contains("运行依赖与版本"))
        assertFalse(text.contains("\"pom_source\""))
        assertTrue(text.contains("https://github.com/cjtestuse/ZiDongHua"))
        assertFalse(store.hasAcceptedCurrentVersion())
        reader.pause().stop().destroy()
    }

    private fun consentDialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun activity() = Robolectric.buildActivity(ScenarioActivity::class.java).also { controller ->
        com.xm.zidonghua.recovery.StartupReadiness.ready.value = true
        val activity = controller.get()
        activity.setTheme(R.style.AppTheme)
        val hilt = requireNotNull(ScenarioActivity::class.java.superclass)
        hilt.getDeclaredField("injected").apply { isAccessible = true }.set(activity, true)
        hilt.getDeclaredField("componentManager").apply { isAccessible = true }
            .set(activity, mockk<ActivityComponentManager>(relaxed = true))
        ScenarioActivity::class.java.getDeclaredField("scenarioViewModel\$delegate")
            .apply { isAccessible = true }.set(activity, lazy { mockk<ScenarioViewModel>(relaxed = true) })
        // Exercise the real activity gate; scene rendering and service sessions have separate tests.
        activity.supportFragmentManager.fragmentFactory = object : FragmentFactory() {
            override fun instantiate(classLoader: ClassLoader, className: String): Fragment = Fragment()
        }
    }
}
