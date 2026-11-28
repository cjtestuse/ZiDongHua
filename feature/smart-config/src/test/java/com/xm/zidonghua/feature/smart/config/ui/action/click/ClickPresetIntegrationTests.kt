/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.feature.smart.config.ui.action.click

import android.content.Context
import android.graphics.Point
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.ui.model.ClickMode
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class ClickPresetIntegrationTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val repository = mockk<IRepository>(relaxed = true)
    private val scene = Scenario(Identifier(databaseId = 1), "Presets", 600)
    private val event = RuleEvent(Identifier(databaseId = 10), scene.id, "Rule", AND)
    private lateinit var edition: EditionRepository
    private lateinit var model: ClickViewModel
    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        coEvery { repository.getScenario(1) } returns scene
        coEvery { repository.getRules(1) } returns listOf(event)
        coEvery { repository.getCounters(1) } returns emptyList()
        edition = EditionRepository(repository, mockk(relaxed = true))
        model = ClickViewModel(context, mockk(relaxed = true), edition)
    }
    @After fun cleanup() { model.viewModelScope.cancel(); Dispatchers.resetMain() }
    private suspend fun start(saved: Boolean = false): Click {
        assertTrue(edition.startEdition(1)); edition.startEventEdition(event)
        val click = edition.editedItemsBuilder.createNewClick(context).copy(position = Point(20,40))
        edition.startActionEdition(click)
        if (saved) { edition.upsertEditedAction(); edition.startActionEdition(click) }
        return click
    }
    @Test fun `saved click can become double triple and single without expanding or changing its id`() = runTest {
        val click = start(saved = true)
        for ((mode,count) in listOf(ClickMode.Double to 2, ClickMode.Triple to 3, ClickMode.Single to 1)) {
            model.selectClickMode(mode)
            edition.upsertEditedAction()
            val saved = edition.editionState.getEditedEventActions<Action>()!!.single() as Click
            assertEquals(click.id, saved.id); assertEquals(click.position, saved.position)
            assertEquals(count, saved.repeatCount); assertFalse(saved.isRepeatInfinite)
            assertEquals(if (count > 1) 100L else 0L, saved.repeatDelayMs)
            edition.startActionEdition(saved)
            assertEquals(mode.name(context), model.uiState.first { it?.repeatCount == count }!!.clickModeSummary)
        }
    }
    @Test fun `new clicks use the same presets and persist as a single action`() = runTest {
        val click = start()
        model.selectClickMode(ClickMode.Triple); edition.upsertEditedAction()
        val saved = edition.editionState.getEditedEventActions<Action>()!!.single() as Click
        assertEquals(click.id,saved.id); assertEquals(3,saved.repeatCount)
        val fresh = edition.editedItemsBuilder.createNewClick(context)
        assertEquals(1,fresh.repeatCount); assertEquals(1L,fresh.pressDuration)
    }
    @Test fun `presets preserve custom name condition reference and offset`() = runTest {
        val click = start().copy(name="Custom target", positionType=Click.PositionType.ON_DETECTED_CONDITION,
            position=null, clickOnConditionId=Identifier(databaseId=50), clickOffset=Point(3,7))
        edition.startActionEdition(click); model.selectClickMode(ClickMode.Double)
        val actual = model.getEditedClick()!!
        assertEquals("Custom target",actual.name); assertEquals(click.clickOnConditionId,actual.clickOnConditionId)
        assertEquals(click.clickOffset,actual.clickOffset); assertEquals(click.positionType,actual.positionType)
    }
    @Test @Config(qualifiers="zh-rCN") fun `managed names follow mode while manual count drives the actual summary`() = runTest {
        start(); model.selectClickMode(ClickMode.Double)
        assertEquals("双击",model.getEditedClick()!!.name)
        model.setRepeatCount(3)
        assertEquals("三击",model.uiState.first { it?.repeatCount==3 }!!.clickModeSummary)
        assertEquals("三击",model.getEditedClick()!!.name)
        model.setRepeatCount(7)
        assertEquals("自定义点击",model.uiState.first { it?.repeatCount==7 }!!.clickModeSummary)
        model.toggleInfiniteRepeat(); model.selectClickMode(ClickMode.Single)
        assertFalse(model.getEditedClick()!!.isRepeatInfinite); assertEquals(1,model.getEditedClick()!!.repeatCount)
    }
    @Test fun `opening saved double or custom values never normalizes them`() = runTest {
        start()
        for (click in listOf(model.getEditedClick()!!.copy(repeatCount=2,repeatDelayMs=245,pressDuration=87),
                model.getEditedClick()!!.copy(repeatCount=7,isRepeatInfinite=true,repeatDelayMs=125))) {
            edition.startActionEdition(click)
            model.uiState.first { it?.repeatCount==click.repeatCount }
            assertEquals(click,model.getEditedClick())
        }
    }
    @Test fun `long press preset and returning to single cannot leave a long-press duration`() = runTest {
        start(saved=true); model.selectClickMode(ClickMode.LongPress)
        assertEquals(500L,model.getEditedClick()!!.pressDuration)
        model.selectClickMode(ClickMode.Single)
        assertTrue(model.getEditedClick()!!.pressDuration!! < 500)
    }
    @Test fun `canceling a saved click edit leaves original parameters intact`() = runTest {
        val click=start(saved=true); model.selectClickMode(ClickMode.Triple); runCurrent()
        assertTrue(model.hasUnsavedModifications()); edition.stopActionEdition()
        assertEquals(listOf(click),edition.editionState.getEditedEventActions<Action>())
    }
    @Test fun `invalid custom repetition remains invalid until corrected`() = runTest {
        start(); model.setRepeatCount(0); assertFalse(model.getEditedClick()!!.isComplete())
        model.setRepeatCount(3); model.setRepeatDelay(-1); assertFalse(model.getEditedClick()!!.isComplete())
        model.setRepeatDelay(0); assertTrue(model.getEditedClick()!!.isComplete())
    }
}
