package com.xm.zidonghua.feature.smart.config.ui.timer

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.ui.bindings.dropdown.TimeUnitDropDownItem
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer.*
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=Application::class)
class TimerCalendarEditorTests {
    private val dispatcher=StandardTestDispatcher()
    private fun id(n:Long)=Identifier(databaseId=n)
    private val timer=TriggerCondition.OnTimerReached(id(4),id(3),"Timer",500,false)
    private val rule=RuleEvent(id(3),id(1),"Rule",AND,listOf(Pause(id(5),id(3),"Wait",0,10)),listOf(timer),repeatCount=2)
    private val repository=mockk<IRepository>(relaxed=true)
    private val edition=EditionRepository(repository,mockk(relaxed=true))
    private val stores=mutableListOf<ViewModelStore>()
    private fun model():TimerReachedConditionViewModel {
        val store=ViewModelStore().also { stores+=it }
        return ViewModelProvider(store,object:ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T = TimerReachedConditionViewModel(edition) as T
        })[TimerReachedConditionViewModel::class.java]
    }
    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        coEvery { repository.getScenario(1) } returns Scenario(id(1),"Test",600)
        coEvery { repository.getRules(1) } returns listOf(rule)
        coEvery { repository.getCounters(1) } returns emptyList()
        runBlocking { assertTrue(edition.startEdition(1)) }
        edition.startEventEdition(rule);edition.startConditionEdition(timer)
    }
    @After fun cleanup() { stores.forEach { it.clear() };Dispatchers.resetMain() }
    private fun current()=checkNotNull(edition.editionState.getEditedCondition<TriggerCondition.OnTimerReached>())

    @Test fun `switching modes keeps elapsed values and daily plans do not require a delay`()=runTest {
        val vm=model();assertEquals(TimerScheduleMode.DELAY,vm.calendarConfiguration.first().mode)
        vm.setTimeUnit(TimeUnitDropDownItem.Seconds);assertEquals("500",vm.duration.first())
        vm.setScheduleMode(TimerScheduleMode.DAILY);assertEquals("0 8 * * *",current().cronExpression);assertTrue(vm.conditionCanBeSaved.first())
        assertEquals(2,vm.calendarConfiguration.first().finiteRuleLimit)
        vm.setScheduleTime(21,35);assertEquals("35 21 * * *",current().cronExpression)
        vm.setScheduleMode(TimerScheduleMode.DELAY);assertNull(current().cronExpression);assertEquals(500_000,current().durationMs)
        vm.setDurationInput("1.25");assertEquals(1250,current().durationMs)
    }
    @Test fun `weekly choices including Sunday share one expression and empty choices block saving`()=runTest {
        val vm=model();vm.setScheduleMode(TimerScheduleMode.WEEKLY)
        vm.setScheduleWeekday(3,true);vm.setScheduleWeekday(0,true)
        assertEquals("0 8 * * 0,1,3",current().cronExpression)
        for(day in listOf(0,1,3))vm.setScheduleWeekday(day,false)
        assertFalse(vm.conditionCanBeSaved.first())
        val config=vm.calendarConfiguration.first()
        assertTrue(calendarPreview(config,0,TimeZone.getTimeZone("UTC")).emptyWeekdays)
        vm.setScheduleWeekday(5,true);assertTrue(vm.conditionCanBeSaved.first());assertEquals("0 8 * * 5",current().cronExpression)
    }
    @Test fun `monthly plan uses selected date and time`()=runTest {
        val vm=model();vm.setScheduleMode(TimerScheduleMode.MONTHLY);vm.setScheduleMonthDay(31);vm.setScheduleTime(14,45)
        assertEquals("45 14 31 * *",current().cronExpression)
        val now=SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.ROOT).apply { timeZone=TimeZone.getTimeZone("UTC") }.parse("2026-04-01 00:00")!!.time
        val preview=calendarPreview(vm.calendarConfiguration.first(),now,TimeZone.getTimeZone("UTC"))
        assertEquals(3,preview.nextTimes.size)
        assertEquals("2026-05-31 14:45",SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.ROOT).apply { timeZone=TimeZone.getTimeZone("UTC") }.format(preview.nextTimes.first()))
    }
    @Test fun `advanced edits validate the current text rather than retaining an earlier valid expression`()=runTest {
        val vm=model();vm.setScheduleMode(TimerScheduleMode.CRON)
        vm.setCronExpression("  0 8 * * mon-fri  ");assertTrue(vm.conditionCanBeSaved.first())
        vm.normalizeSchedule();assertEquals("0 8 * * MON-FRI",current().cronExpression)
        for(invalid in listOf("","0 * * * * *","*/0 * * * *","0 8 30 2 *")) {
            vm.setCronExpression(invalid);assertFalse(invalid,vm.conditionCanBeSaved.first())
            assertNotNull(calendarPreview(vm.calendarConfiguration.first(),0,TimeZone.getTimeZone("UTC")).error)
        }
        vm.setCronExpression("*/15 * * * *");assertTrue(vm.conditionCanBeSaved.first())
    }
    @Test fun `stored weekly and advanced plans reopen with the appropriate controls`()=runTest {
        edition.updateEditedCondition(timer.copy(cronExpression="30 9 * * MON,WED,FRI"))
        val weekly=model();val config=weekly.calendarConfiguration.first()
        assertEquals(TimerScheduleMode.WEEKLY,config.mode);assertEquals(setOf(1,3,5),config.weekdays);assertEquals(9,config.hour);assertEquals(30,config.minute)
        edition.updateEditedCondition(timer.copy(cronExpression="*/15 8-18 * * MON-FRI"))
        assertEquals(TimerScheduleMode.CRON,model().calendarConfiguration.first().mode)
    }
    @Test fun `Chinese keyboard punctuation has the same preview and saved plan as ASCII`()=runTest {
        val vm=model();vm.setScheduleMode(TimerScheduleMode.CRON)
        vm.setCronExpression("０　８　＊　＊　ｍｏｎ－ｆｒｉ")
        assertTrue(vm.conditionCanBeSaved.first())
        val preview=calendarPreview(vm.calendarConfiguration.first(),0,TimeZone.getTimeZone("UTC"))
        assertNull(preview.error);assertEquals(3,preview.nextTimes.size)
        vm.normalizeSchedule();assertEquals("0 8 * * MON-FRI",current().cronExpression)
    }
    @Test fun `cancelling an edited plan keeps the original parent rule and does not write storage`()=runTest {
        val vm=model();vm.setScheduleMode(TimerScheduleMode.CRON);vm.setCronExpression("*/5 * * * *")
        edition.stopConditionEdition()
        assertEquals(timer,edition.editionState.getEditedEventConditions<TriggerCondition>()!!.single())
        assertEquals(2,(edition.editionState.getEditedEvent() as RuleEvent).repeatCount)
        coVerify(exactly=0) { repository.updateScenario(any(),any(),any()) }
    }
}
