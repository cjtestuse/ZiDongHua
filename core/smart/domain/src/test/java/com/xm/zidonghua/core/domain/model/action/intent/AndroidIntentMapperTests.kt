package com.xm.zidonghua.core.domain.model.action.intent

import android.content.ComponentName
import android.content.Intent as AndroidIntent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class AndroidIntentMapperTests {
    private val id = Identifier(databaseId = 1)
    private val target = ComponentName("test.launcher", "test.launcher.IconAlias")
    private fun action(advanced: Boolean = false, broadcast: Boolean = false) = Intent(
        id, id, "Launch", 0, advanced, broadcast, AndroidIntent.ACTION_MAIN, target,
        AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_CLEAR_TOP,
        listOf(IntentExtra(id, id, "test.extra", "value")),
    )

    @Test fun `ordinary application call matches a launcher icon and preserves the selected alias`() {
        val result = action().toAndroidIntent()
        val launcher = AndroidIntent.makeMainActivity(target)
        assertTrue(launcher.filterEquals(result))
        assertEquals(AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED, result.flags)
        assertEquals(0, result.flags and AndroidIntent.FLAG_ACTIVITY_CLEAR_TOP)
        assertEquals("value", result.getStringExtra("test.extra"))
    }

    @Test fun `ordinary saved calls do not reuse stale advanced actions or task flags`() {
        val result = action().copy(intentAction = AndroidIntent.ACTION_VIEW, flags = 0).toAndroidIntent()
        assertEquals(AndroidIntent.ACTION_MAIN, result.action)
        assertEquals(setOf(AndroidIntent.CATEGORY_LAUNCHER), result.categories)
        assertTrue(result.flags and AndroidIntent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun `advanced activity keeps its explicit action flags and component without adding a category`() {
        val result = action(advanced = true).copy(intentAction = "test.CUSTOM").toAndroidIntent()
        assertEquals("test.CUSTOM", result.action)
        assertEquals(action().flags, result.flags)
        assertEquals(target, result.component)
        assertNull(result.categories)
        assertEquals("value", result.getStringExtra("test.extra"))
    }

    @Test fun `switching an application MAIN call to advanced mode keeps launcher semantics and chosen flags`() {
        val original = action().copy(flags = AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val advanced = original.copy(isAdvanced = true).toAndroidIntent()
        assertTrue(original.toAndroidIntent().filterEquals(advanced))
        assertEquals(original.flags, advanced.flags)
        assertEquals("value", advanced.getStringExtra("test.extra"))
    }

    @Test fun `broadcasts preserve the action flags extras and optional component`() {
        for (advanced in listOf(false, true)) {
            val original = action(advanced, broadcast = true).copy(intentAction = "test.BROADCAST", componentName = null, flags = 0)
            val result = original.toAndroidIntent()
            assertEquals("test.BROADCAST", result.action)
            assertEquals(0, result.flags)
            assertNull(result.component)
            assertNull(result.categories)
            assertEquals("value", result.getStringExtra("test.extra"))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `ordinary application call without a target cannot launch an unrelated app`() {
        action().copy(componentName = null).toAndroidIntent()
    }
}
