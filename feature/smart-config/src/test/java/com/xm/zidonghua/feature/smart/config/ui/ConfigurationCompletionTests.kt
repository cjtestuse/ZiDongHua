package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Intent
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.action.intent.IntentExtra
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ConfigurationCompletionTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun id(n: Long) = Identifier(databaseId = n)
    private val store = mockk<IRepository>(relaxed = true)
    private val bitmaps = mockk<BitmapRepository>(relaxed = true)
    private val edition = EditionRepository(store, bitmaps)
    private val rule = RuleEvent(id(2), id(1), "Rule", AND, listOf(Pause(id(3), id(2), "Wait", 0, 100)))
    private suspend fun open() {
        coEvery { store.getScenario(1) } returns Scenario(id(1), "Scene", 600)
        coEvery { store.getRules(1) } returns listOf(rule)
        coEvery { store.getCounters(1) } returns emptyList()
        assertTrue(edition.startEdition(1)); edition.startEventEdition(rule)
    }
    @Test fun `all new condition types have distinct meaningful names and copying preserves a custom name`() = runTest {
        open(); val b = edition.editedItemsBuilder
        coEvery { bitmaps.saveImageConditionBitmap(any(), any()) } returns "Condition_test.png"
        val image = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val conditions = listOf(b.createNewColorCondition(app, 0xff0000, Rect(0,0,2,2)), b.createNewNumberCondition(app),
            b.createNewTextCondition(app), b.createNewImageCondition(app, Rect(0,0,2,2), image),
            b.createNewOnBroadcastReceived(app), b.createNewOnCounterReached(app), b.createNewOnTimerReached(app))
        image.recycle()
        assertEquals(7, conditions.map { it.name }.distinct().size)
        assertTrue(conditions.all { it.name.isNotBlank() })
        val original = b.createNewTextCondition(app).copy(name = "Keep custom name")
        assertEquals("Keep custom name", b.createNewScreenConditionFrom(original).name)
    }
    @Test fun `new application calls have a real initial flags value but still require a selected target`() = runTest {
        open(); val action = edition.editedItemsBuilder.createNewIntent(app)
        assertEquals(android.content.Intent.FLAG_ACTIVITY_NEW_TASK, action.flags)
        val partial = action.copy(isAdvanced = false, intentAction = android.content.Intent.ACTION_MAIN)
        assertFalse(partial.isComplete())
        assertTrue(partial.copy(componentName = ComponentName("test.target", "test.target.Entry")).isComplete())
    }
    @Test fun `whitespace actions and extra keys cannot be saved while a real broadcast needs no component`() {
        val call = Intent(id(1), id(2), "Call", 0, true, true, "test.ACTION", null, 0)
        assertTrue(call.isComplete())
        for (blank in listOf("", " ", "\n\t")) {
            assertFalse(call.copy(intentAction = blank).isComplete())
            assertFalse(TriggerCondition.OnBroadcastReceived(id(3), id(2), "Signal", blank).isComplete())
            assertFalse(IntentExtra(id(4), id(1), blank, "data").isComplete())
        }
        assertTrue(IntentExtra(id(4), id(1), "key", "").isComplete())
    }
}
