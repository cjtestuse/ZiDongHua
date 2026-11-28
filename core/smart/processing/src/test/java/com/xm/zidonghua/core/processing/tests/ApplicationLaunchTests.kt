package com.xm.zidonghua.core.processing.tests

import android.content.ComponentName
import android.content.Intent as AndroidIntent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.*
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Intent
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.data.processor.ActionExecutor
import com.xm.zidonghua.core.processing.data.processor.state.ProcessingState
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class ApplicationLaunchTests {
    private val id = Identifier(databaseId = 1)
    private val target = ComponentName("test.launcher", "test.launcher.Entry")
    private fun action(advanced: Boolean = false, broadcast: Boolean = false) = Intent(
        id, id, "Launch", 0, advanced, broadcast, AndroidIntent.ACTION_MAIN, target,
        AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_CLEAR_TOP,
    )

    @Test fun `normal execution and step debugging send identical launcher requests`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (strict in listOf(false, true)) {
                val android = mockk<AndroidActionExecutor>(relaxed = true)
                coEvery { android.startActivityWithDiagnostics(any(), any()) } coAnswers {
                    ActivityLaunchResult(secondArg<ActivityLaunchRequest>().trace, ActivityLaunchStatus.TARGET_VISIBLE)
                }
                every { android.getActivityLaunchResult(any()) } returns null
                coEvery { android.awaitActivityLaunchResult(any()) } returns null
                val executor = ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false, strictExecution = strict)
                val action = action()
                val started = testScheduler.currentTime
                executor.executeActions(RuleEvent(id, id, "Rule", AND, listOf(action)))
                val sent = slot<AndroidIntent>()
                val trace = slot<ActivityLaunchRequest>()
                coVerify(exactly = 1) { android.startActivityWithDiagnostics(capture(sent), capture(trace)) }
                assertEquals(if (strict) 1 else 0, trace.captured.mode)
                assertEquals(executor.diagnosticRunId, trace.captured.run)
                assertEquals(0, trace.captured.action)
                assertEquals(false, trace.captured.advanced)
                assertNull(executor.lastActivityLaunchNotice)
                assertEquals(1000L, testScheduler.currentTime - started)
                assertTrue(AndroidIntent.makeMainActivity(target).filterEquals(sent.captured))
                assertEquals(AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED, sent.captured.flags)
                verify(exactly = 0) { android.sendBroadcast(any()) }
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `a rejected launch fails both ordinary execution and step debugging without continuing`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (strict in listOf(false, true)) {
                val android = mockk<AndroidActionExecutor>(relaxed = true)
                coEvery { android.startActivityWithDiagnostics(any(), any()) } coAnswers {
                    ActivityLaunchResult(secondArg<ActivityLaunchRequest>().trace, ActivityLaunchStatus.REJECTED,
                        ActivityLaunchFailure.ACTIVITY_NOT_FOUND)
                }
                val executor = ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false, strictExecution = strict)
                val failure = runCatching { executor.executeActions(RuleEvent(id, id, "Rule", AND, listOf(action()))) }.exceptionOrNull()
                assertTrue(failure is IllegalStateException)
                assertTrue(failure!!.message!!.contains("原因码 2"))
                verify(exactly = 0) { android.getActivityLaunchResult(any()) }
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `a dispatched but unconfirmed ordinary launch fails instead of continuing on the wrong screen`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            coEvery { android.startActivityWithDiagnostics(any(), any()) } coAnswers {
                ActivityLaunchResult(secondArg<ActivityLaunchRequest>().trace, ActivityLaunchStatus.PENDING)
            }
            every { android.getActivityLaunchResult(any()) } returns null
                coEvery { android.awaitActivityLaunchResult(any()) } returns null
            val executor = ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false, strictExecution = true)
            val failure = runCatching { executor.executeActions(RuleEvent(id, id, "Rule", AND, listOf(action()))) }.exceptionOrNull()
            assertTrue(failure is ActivityLaunchException)
            assertEquals(ActivityLaunchFailure.TARGET_NOT_OBSERVED, (failure as ActivityLaunchException).result.failure)
            assertEquals(ActivityLaunchStatus.PENDING, executor.lastActivityLaunchNotice)
            assertEquals(1000L, testScheduler.currentTime)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `unchanged failed conditions log once and becoming eligible correlates the rule with its launch`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val log = com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
        val gates = mutableListOf<Map<com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric, Long>>()
        mockkObject(log)
        every { log.record(any(), any(), any()) } answers {
            if (firstArg<com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent>() ==
                com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent.LAUNCH_RULE_GATE) gates += secondArg<Map<com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric, Long>>()
        }
        val android = mockk<AndroidActionExecutor>(relaxed = true)
        coEvery { android.startActivityWithDiagnostics(any(), any()) } coAnswers {
            ActivityLaunchResult(secondArg<ActivityLaunchRequest>().trace, ActivityLaunchStatus.TARGET_VISIBLE)
        }
        every { android.getActivityLaunchResult(any()) } returns null
                coEvery { android.awaitActivityLaunchResult(any()) } returns null
        val counter = com.xm.zidonghua.core.domain.model.counter.Counter("private.counter", 0.0, id)
        val condition = com.xm.zidonghua.core.domain.model.condition.TriggerCondition.OnCounterCountReached(
            Identifier(databaseId = 2), id, "private.condition", counter.counterName,
            com.xm.zidonghua.core.domain.model.counter.ComparisonOperation.EQUALS,
            com.xm.zidonghua.core.domain.model.counter.CounterOperationValue.Number(1.0))
        val rule = RuleEvent(id, id, "private.rule", AND, listOf(action()), listOf(condition), isRepeatInfinite = true)
        val processor = com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor(null, mockk(relaxed = true),
            false,listOf(rule), listOf(counter), { _, _, _ -> null }, android,
            onStopRequested = {}, progressListener = null)
        try {
            processor.onScenarioStart(androidx.test.core.app.ApplicationProvider.getApplicationContext())
            repeat(50) { assertFalse(processor.process()) }
            assertEquals(1, gates.size)
            assertEquals(4L, gates.single()[com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric.REASON])
            coVerify(exactly = 0) { android.startActivityWithDiagnostics(any(), any()) }
            processor.processingState.setCounterValue(counter.counterName, 1.0)
            assertTrue(processor.process())
            assertEquals(2, gates.size)
            val request = slot<ActivityLaunchRequest>()
            coVerify { android.startActivityWithDiagnostics(any(), capture(request)) }
            assertEquals(0L, gates.last()[com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric.REASON])
            assertEquals(request.captured.run, gates.last()[com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric.RUN])
            assertFalse(gates.toString().contains("private."))
        } finally { processor.onScenarioEnd(); unmockkObject(log); Dispatchers.resetMain() }
    }

    @Test fun `a slow ordinary launch waits for observation before allowing the next action`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (strict in listOf(false, true)) {
                val android = mockk<AndroidActionExecutor>(relaxed = true)
                coEvery { android.startActivityWithDiagnostics(any(), any()) } coAnswers {
                    ActivityLaunchResult(secondArg<ActivityLaunchRequest>().trace, ActivityLaunchStatus.PENDING)
                }
                coEvery { android.awaitActivityLaunchResult(any()) } coAnswers {
                    kotlinx.coroutines.delay(1500)
                    ActivityLaunchResult(firstArg(), ActivityLaunchStatus.TARGET_VISIBLE)
                }
                val executor = ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false, strictExecution = strict)
                val started = testScheduler.currentTime
                executor.executeActions(RuleEvent(id, id, "Rule", AND, listOf(action())))
                assertEquals(2500L, testScheduler.currentTime - started)
                assertNull(executor.lastActivityLaunchNotice)
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `a visible login handoff continues with an identity notice rather than a false launch failure`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            coEvery { android.startActivityWithDiagnostics(any(), any()) } coAnswers {
                ActivityLaunchResult(secondArg<ActivityLaunchRequest>().trace, ActivityLaunchStatus.PENDING)
            }
            coEvery { android.awaitActivityLaunchResult(any()) } answers {
                ActivityLaunchResult(firstArg(), ActivityLaunchStatus.WINDOW_CHANGED)
            }
            val executor = ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false)
            executor.executeActions(RuleEvent(id, id, "Rule", AND, listOf(action())))
            assertEquals(ActivityLaunchStatus.WINDOW_CHANGED, executor.lastActivityLaunchNotice)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `an unreadable window is an unconfirmed dispatch rather than an invented OS rejection`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val android = mockk<AndroidActionExecutor>(relaxed = true)
            coEvery { android.startActivityWithDiagnostics(any(), any()) } coAnswers {
                ActivityLaunchResult(secondArg<ActivityLaunchRequest>().trace, ActivityLaunchStatus.PENDING)
            }
            coEvery { android.awaitActivityLaunchResult(any()) } answers {
                ActivityLaunchResult(firstArg(), ActivityLaunchStatus.WINDOW_UNAVAILABLE)
            }
            val executor = ActionExecutor(android, ProcessingState(emptyList(), emptyList()), false)
            executor.executeActions(RuleEvent(id, id, "Rule", AND, listOf(action())))
            assertEquals(ActivityLaunchStatus.WINDOW_UNAVAILABLE, executor.lastActivityLaunchNotice)
        } finally { Dispatchers.resetMain() }
    }
}
