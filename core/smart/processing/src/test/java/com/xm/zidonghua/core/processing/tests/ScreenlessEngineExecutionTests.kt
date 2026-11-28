package com.xm.zidonghua.core.processing.tests

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.display.recorder.DisplayRecorder
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.data.*
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepositoryImpl
import io.mockk.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class ScreenlessEngineExecutionTests {
    private val id=Identifier(databaseId=1)
    private val recorder=mockk<DisplayRecorder>(relaxed=true)
    private val display=mockk<com.xm.zidonghua.core.display.config.DisplayConfigManager>(relaxed=true)
    private val androidExecutor=mockk<AndroidActionExecutor>(relaxed=true)
    private fun scene()=Scenario(id,"Direct",720)
    private fun rule(duration:Long=10)=RuleEvent(id,id,"Direct",AND,actions=listOf(Pause(Identifier(databaseId=2),id,"Wait",0,duration)))
    private fun TestScope.engine(sceneRunner: com.xm.zidonghua.core.processing.data.processor.SceneActionExecutor = mockk(relaxed=true))=DetectorEngine(
        ioDispatcher=StandardTestDispatcher(testScheduler),displayConfigManager=display,
        bitmapRepository=mockk(relaxed=true),scalingManager=mockk(relaxed=true),displayRecorder=recorder,
        actionExecutor=androidExecutor,settingsRepository=mockk(relaxed=true),appComponentsProvider=mockk(relaxed=true),ocrModelsRepository=mockk(relaxed=true),sceneExecutor=sceneRunner)

    @Test fun `empty and unfinished strategies cannot start processing even through a direct request`()=runTest {
        val engine=engine();val repository=mockk<IRepository>(relaxed=true)
        var rules=emptyList<RuleEvent>()
        coEvery { repository.getScenario(1) } returns scene()
        coEvery { repository.getRules(1) } answers { rules }
        every { repository.getRulesFlow(1) } answers { kotlinx.coroutines.flow.flowOf(rules) }
        val dispatcher=StandardTestDispatcher(testScheduler)
        val processing=SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(),dispatcher,dispatcher,repository,engine)
        processing.setScenarioId(id);processing.prepareWithoutScreenRecord()
        for (unfinished in listOf(emptyList(),listOf(rule().copy(actions=emptyList())),listOf(rule().copy(enabledOnStart=false)))) {
            rules=unfinished
            assertFalse(processing.canStartDetection.first())
            processing.startDetection(ApplicationProvider.getApplicationContext())
            runCurrent();assertFalse(processing.isRunning());assertEquals(DetectorState.READY,engine.state.value)
        }
        processing.stopScreenRecord();advanceUntilIdle()
        coVerify { recorder wasNot Called };coVerify { androidExecutor wasNot Called }
    }
    @Test fun `pending configuration load reports starting rejects duplicates and can be cancelled without a late run`() = runTest {
        val engine = engine(); val repository = mockk<IRepository>(relaxed = true)
        val gate = CompletableDeferred<List<RuleEvent>>()
        coEvery { repository.getScenario(1) } returns scene()
        coEvery { repository.getRules(1) } coAnswers { gate.await() }
        every { repository.getRulesFlow(1) } returns kotlinx.coroutines.flow.flowOf(listOf(rule()))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val processing = SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(), dispatcher, dispatcher, repository, engine)
        processing.setScenarioId(id, false); processing.prepareWithoutScreenRecord()
        val request = launch { processing.startDetection(ApplicationProvider.getApplicationContext()) }
        runCurrent()
        assertTrue(processing.isRunning())
        assertEquals(com.xm.zidonghua.core.processing.domain.model.DetectionState.STARTING, processing.detectionState.first())
        processing.startDetection(ApplicationProvider.getApplicationContext())
        coVerify(exactly = 1) { repository.getRules(1) }
        processing.stopDetection(); runCurrent(); gate.complete(listOf(rule())); advanceUntilIdle()
        assertTrue(request.isCancelled)
        assertFalse(processing.isRunning()); assertEquals(DetectorState.READY, engine.state.value)
        coVerify(exactly = 0) { androidExecutor.beginTouchPlaybackSession() }
        processing.stopScreenRecord(); advanceUntilIdle()
    }

    @Test fun `screenless run completes without calling recorder or detector factory`()=runTest {
        val engine=engine();engine.prepareWithoutScreenRecord();assertEquals(DetectorState.READY,engine.state.value)
        engine.startDetection(ApplicationProvider.getApplicationContext(),scene(),listOf(rule()),emptyList(), false) { error("Native detector requested") }
        advanceTimeBy(50);runCurrent();assertEquals(DetectorState.READY,engine.state.value)
        engine.stopScreenRecord();advanceUntilIdle();assertEquals(DetectorState.CREATED,engine.state.value)
        coVerify { recorder wasNot Called }
    }

    @Test fun `first action waits for the menu frame and cancellation discards its queued start`() = runTest {
        val engine = engine(); val repository = mockk<IRepository>(relaxed = true)
        val frame = CompletableDeferred<Unit>()
        coEvery { repository.getScenario(1) } returns scene()
        coEvery { repository.getRules(1) } returns listOf(rule(10_000))
        coEvery { repository.getCounters(1) } returns emptyList()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val processing = SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(), dispatcher,
            dispatcher, repository, engine)
        processing.setStartPresentation(this) { frame.await(); true }
        processing.setScenarioId(id, false); processing.prepareWithoutScreenRecord()
        val request = launch { processing.startDetection(ApplicationProvider.getApplicationContext()) }
        runCurrent()
        assertEquals(DetectorState.READY, engine.state.value)
        assertTrue(processing.isRunning())
        coVerify(exactly = 0) { androidExecutor.beginTouchPlaybackSession() }
        processing.stopDetection(); runCurrent()
        frame.complete(Unit); advanceUntilIdle()
        assertTrue(request.isCancelled)
        assertEquals(DetectorState.READY, engine.state.value)
        assertFalse(processing.isRunning())
        coVerify(exactly = 0) { androidExecutor.beginTouchPlaybackSession() }
        processing.stopScreenRecord(); advanceUntilIdle()
    }

    @Test fun `a committed menu frame releases exactly one pending execution`() = runTest {
        val engine = engine(); val repository = mockk<IRepository>(relaxed = true)
        val frame = CompletableDeferred<Unit>()
        coEvery { repository.getScenario(1) } returns scene()
        coEvery { repository.getRules(1) } returns listOf(rule(10_000))
        coEvery { repository.getCounters(1) } returns emptyList()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val processing = SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(), dispatcher,
            dispatcher, repository, engine)
        processing.setStartPresentation(this) { frame.await(); true }
        processing.setScenarioId(id, false); processing.prepareWithoutScreenRecord()
        val request = launch { processing.startDetection(ApplicationProvider.getApplicationContext()) }
        runCurrent()
        processing.startDetection(ApplicationProvider.getApplicationContext())
        assertEquals(DetectorState.READY, engine.state.value)
        frame.complete(Unit); runCurrent()
        assertTrue(request.isCompleted)
        assertEquals(DetectorState.DETECTING, engine.state.value)
        processing.stopDetection(); processing.stopScreenRecord(); advanceUntilIdle()
    }

    @Test fun `an unconfirmed menu frame never dispatches a first action and exposes the cause`() = runTest {
        val engine = engine(); val repository = mockk<IRepository>(relaxed = true)
        coEvery { repository.getScenario(1) } returns scene()
        coEvery { repository.getRules(1) } returns listOf(rule(10_000))
        coEvery { repository.getCounters(1) } returns emptyList()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val processing = SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(), dispatcher,
            dispatcher, repository, engine)
        processing.setScenarioId(id, false); processing.prepareWithoutScreenRecord()
        processing.setStartPresentation(this) { false }
        processing.startDetection(ApplicationProvider.getApplicationContext()); runCurrent()
        assertEquals(DetectorState.READY, engine.state.value)
        assertFalse(processing.isRunning())
        assertEquals(com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.UI_NOT_READY, engine.executionError.value)
        coVerify(exactly = 0) { androidExecutor.beginTouchPlaybackSession() }
        processing.stopScreenRecord(); advanceUntilIdle()
    }

    @Test fun `replacing controls cancels their pending start and an old owner cannot detach the new controls`() = runTest {
        val engine = engine(); val repository = mockk<IRepository>(relaxed = true)
        val frame = CompletableDeferred<Boolean>()
        coEvery { repository.getScenario(1) } returns scene()
        coEvery { repository.getRules(1) } returns listOf(rule(10_000))
        coEvery { repository.getCounters(1) } returns emptyList()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val processing = SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(), dispatcher,
            dispatcher, repository, engine)
        val oldOwner = Any(); val newOwner = Any()
        processing.setScenarioId(id, false); processing.prepareWithoutScreenRecord()
        processing.setStartPresentation(oldOwner) { frame.await() }
        val oldRequest = launch { processing.startDetection(ApplicationProvider.getApplicationContext()) }
        runCurrent()
        processing.setStartPresentation(newOwner) { true }
        processing.setStartPresentation(oldOwner, null)
        frame.complete(true); runCurrent()
        assertTrue(oldRequest.isCancelled)
        assertEquals(DetectorState.READY, engine.state.value)
        processing.startDetection(ApplicationProvider.getApplicationContext()); runCurrent()
        assertEquals(DetectorState.DETECTING, engine.state.value)
        processing.stopScreenRecord(); advanceUntilIdle()
    }
    @Test fun `full stop cancels a screenless wait and permits a fresh preparation`()=runTest {
        val engine=engine();engine.prepareWithoutScreenRecord()
        engine.startDetection(ApplicationProvider.getApplicationContext(),scene(),listOf(rule(10000)),emptyList(), false)
        runCurrent();assertEquals(DetectorState.DETECTING,engine.state.value)
        engine.stopScreenRecord();advanceUntilIdle();assertEquals(DetectorState.CREATED,engine.state.value)
        engine.prepareWithoutScreenRecord();assertEquals(DetectorState.READY,engine.state.value)
        engine.stopScreenRecord();advanceUntilIdle();coVerify { recorder wasNot Called }
    }
    @Test fun `scene maximum runtime cancels an active action group`()=runTest {
        val engine=engine();val repository=mockk<IRepository>(relaxed=true)
        coEvery { repository.getScenario(1) } returns scene().copy(maxDurationMin=1,isDurationInfinite=false)
        coEvery { repository.getRules(1) } returns listOf(rule(120000))
        coEvery { repository.getCounters(1) } returns emptyList()
        val dispatcher=StandardTestDispatcher(testScheduler)
        val processing=SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(),dispatcher,dispatcher,repository,engine)
        processing.setScenarioId(id);processing.prepareWithoutScreenRecord()
        processing.startDetection(ApplicationProvider.getApplicationContext())
        runCurrent();assertTrue(processing.isRunning());advanceTimeBy(59999);runCurrent();assertTrue(processing.isRunning())
        advanceTimeBy(2);runCurrent();assertFalse(processing.isRunning());assertEquals(DetectorState.READY,engine.state.value)
        processing.stopScreenRecord();advanceUntilIdle();coVerify { recorder wasNot Called }
    }
    @Test fun `new unlimited run is not stopped by the previous finite run deadline`()=runTest {
        val engine=engine();val repository=mockk<IRepository>(relaxed=true)
        var currentScene=scene().copy(maxDurationMin=1,isDurationInfinite=false)
        var currentRule=rule()
        coEvery { repository.getScenario(1) } answers { currentScene }
        coEvery { repository.getRules(1) } answers { listOf(currentRule) }
        coEvery { repository.getCounters(1) } returns emptyList()
        val dispatcher=StandardTestDispatcher(testScheduler)
        val processing=SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(),dispatcher,dispatcher,repository,engine)
        processing.setScenarioId(id);processing.prepareWithoutScreenRecord()
        processing.startDetection(ApplicationProvider.getApplicationContext())
        advanceTimeBy(50);runCurrent();assertFalse(processing.isRunning())
        currentScene=scene().copy(isDurationInfinite=true);currentRule=rule(120000)
        processing.startDetection(ApplicationProvider.getApplicationContext())
        runCurrent();assertTrue(processing.isRunning())
        advanceTimeBy(60001);runCurrent();assertTrue(processing.isRunning())
        processing.stopDetection();processing.stopScreenRecord();advanceUntilIdle()
        coVerify { recorder wasNot Called }
    }
    @Test fun `switching from captured editing to pure actions releases capture before execution`()=runTest {
        every { display.displayConfig } returns com.xm.zidonghua.core.display.config.DisplayConfig(
            sizePx=android.graphics.Point(1080,1920),orientation=android.content.res.Configuration.ORIENTATION_PORTRAIT,safeInsetTopPx=0,roundedCorners=emptyMap())
        coEvery { recorder.validateScreenCapture() } returns true
        val engine=engine();engine.startScreenRecord(0,mockk(relaxed=true),null);runCurrent()
        assertEquals(DetectorState.RECORDING,engine.state.value)
        engine.startDetection(ApplicationProvider.getApplicationContext(),scene(),listOf(rule()),emptyList(), false) { error("Native detector requested") }
        advanceTimeBy(50);runCurrent();assertEquals(DetectorState.READY,engine.state.value)
        assertFalse(engine.screenCaptureStarted.value)
        engine.stopScreenRecord();advanceUntilIdle()
        coVerify(exactly=1) { recorder.stopProjection() };coVerify(exactly=0) { recorder.acquireLatestBitmap() }
    }

    @Test fun `screenless execution respects its configured processing rate`()=runTest {
        val engine=engine();engine.prepareWithoutScreenRecord()
        engine.startDetection(ApplicationProvider.getApplicationContext(),scene().copy(computeRate=2.0),listOf(rule(1).copy(repeatCount=3,isRepeatInfinite=false)),emptyList(),false)
        advanceTimeBy(100);runCurrent()
        assertEquals("Three executions must not finish in an unrestricted burst",DetectorState.DETECTING,engine.state.value)
        advanceTimeBy(1500);runCurrent()
        assertEquals(DetectorState.READY,engine.state.value)
        engine.stopScreenRecord();advanceUntilIdle();coVerify { recorder wasNot Called }
    }

    private fun touchAction() = Touch(Identifier(databaseId=30), id, "Touch", gesture=
        com.xm.zidonghua.core.base.gesture.TouchGesture(listOf(com.xm.zidonghua.core.base.gesture.TouchStroke(0,
            listOf(com.xm.zidonghua.core.base.gesture.TouchPoint(0,100f,100f),com.xm.zidonghua.core.base.gesture.TouchPoint(100,200f,200f))))))

    @Test fun `one engine execution owns an outer input session across separate touch actions`()=runTest {
        every { androidExecutor.performGlobalActionWithResult(any()) } returns true
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        coEvery { androidExecutor.dispatchTouchGesture(any()) } returns true
        val engine=engine();engine.prepareWithoutScreenRecord()
        val second=rule().copy(id=Identifier(databaseId=2),priority=1,actions=listOf(
            SystemAction(Identifier(databaseId=31),Identifier(databaseId=2),"Home",0,SystemAction.Type.HOME),
            touchAction().copy(id=Identifier(databaseId=32),eventId=Identifier(databaseId=2),priority=1)))
        try {
            engine.startDetection(ApplicationProvider.getApplicationContext(),scene(),listOf(rule().copy(actions=listOf(touchAction())),second),emptyList(),false)
            engine.state.first { it == DetectorState.READY }
            assertEquals(DetectorState.READY,engine.state.value)
            coVerify(exactly=2) { androidExecutor.dispatchTouchGesture(any()) }
            coVerify(exactly=3) { androidExecutor.beginTouchPlaybackSession() }
            coVerify(exactly=3) { androidExecutor.endTouchPlaybackSession() }
            engine.stopScreenRecord();advanceUntilIdle()
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `operational input timeout leaves detecting state and exposes a recoverable reason`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val failure=object:IllegalStateException(),com.xm.zidonghua.core.base.diagnostics.DiagnosticFailure {
            override val diagnosticReason=com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.INPUT_TIMEOUT
            override val diagnosticCode=1L
        }
        coEvery { androidExecutor.dispatchTouchGesture(any()) } throws failure
        val engine=engine();engine.prepareWithoutScreenRecord()
        try {
            engine.startDetection(ApplicationProvider.getApplicationContext(),scene(),listOf(rule().copy(actions=listOf(touchAction()))),emptyList(),false)
            advanceUntilIdle()
            assertEquals(DetectorState.READY,engine.state.value)
            assertEquals(com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.INPUT_TIMEOUT,engine.executionError.value)
            coVerify(exactly=2) { androidExecutor.endTouchPlaybackSession() }
            engine.stopScreenRecord();advanceUntilIdle()
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `child completes three rounds before returning and parent repeats two rounds in one session`()=runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo=mockk<IRepository>(relaxed=true)
        val childId=Identifier(databaseId=20)
        fun marker(owner:Identifier,name:String)=Intent(Identifier(databaseId=owner.databaseId+100),owner,name,0,true,true,
            "org.zdh.cycleqa."+name,android.content.ComponentName("org.zdh.cycleqa","org.zdh.cycleqa.ProbeReceiver"),0)
        val child=scene().copy(id=childId,executionCount=3)
        val childRule=rule().copy(id=childId,scenarioId=childId,actions=listOf(marker(childId,"CHILD")))
        coEvery {repo.getScenario(20)} returns child;coEvery{repo.getRules(20)} returns listOf(childRule)
        coEvery{repo.getCounters(20)} returns emptyList()
        val order=mutableListOf<String>()
        every{androidExecutor.sendBroadcast(any())} answers{order+=firstArg<android.content.Intent>().action!!.substringAfterLast('.')}
        val runner=com.xm.zidonghua.core.processing.data.processor.SceneActionExecutor(repo)
        val engine=engine(runner)
        val rootRule=rule().copy(actions=listOf(RunScene(Identifier(databaseId=5),id,"Call",0,childId,"Child"),marker(id,"ROOT")))
        try {
            // A call may reach a child with screen conditions, so the normal entry prepares capture.
            every { display.displayConfig } returns com.xm.zidonghua.core.display.config.DisplayConfig(
                android.graphics.Point(1080,1920),android.content.res.Configuration.ORIENTATION_PORTRAIT,0,emptyMap())
            coEvery { recorder.validateScreenCapture() } returns true
            coEvery { recorder.acquireLatestFrame() } returns com.xm.zidonghua.core.display.recorder.CapturedFrame(mockk<android.graphics.Bitmap>(relaxed=true),1)
            engine.startScreenRecord(0,android.content.Intent(),null);runCurrent()
            assertEquals(DetectorState.RECORDING,engine.state.value)
            engine.startDetection(ApplicationProvider.getApplicationContext(),scene().copy(executionCount=2),listOf(rootRule),emptyList(),false,
                imageDetectorFactory={mockk<com.xm.zidonghua.core.detection.ImageDetector>(relaxed=true)})
            // Intent construction deliberately uses Default; let its real workers return before advancing virtual delays.
            repeat(100) {
                if (engine.state.value != DetectorState.RECORDING || order.size < 8) {
                    withContext(Dispatchers.Default) { Thread.yield() }
                    advanceTimeBy(100); runCurrent()
                }
            }
            assertEquals("state=${engine.state.value}; error=${engine.executionError.value}",
                listOf("CHILD","CHILD","CHILD","ROOT","CHILD","CHILD","CHILD","ROOT"),order)
            assertEquals(DetectorState.RECORDING,engine.state.value)
            coVerify(exactly=1){androidExecutor.beginTouchPlaybackSession()}
        }finally{engine.stopScreenRecord();advanceUntilIdle();Dispatchers.resetMain()}
    }

    @Test fun `scene total time limit cancels unlimited rounds without restarting its deadline`()=runTest {
        val engine=engine();val repo=mockk<IRepository>(relaxed=true)
        val scene=scene().copy(executionCount=3,isExecutionInfinite=true,maxDurationMin=1,isDurationInfinite=false)
        coEvery{repo.getScenario(1)} returns scene;coEvery{repo.getRules(1)} returns listOf(rule(1000))
        coEvery{repo.getCounters(1)} returns emptyList();every{repo.getRulesFlow(1)} returns kotlinx.coroutines.flow.flowOf(listOf(rule(1000)))
        val dispatcher=StandardTestDispatcher(testScheduler)
        val processing=SmartProcessingRepositoryImpl(ApplicationProvider.getApplicationContext(),dispatcher,dispatcher,repo,engine)
        processing.setScenarioId(id,false);processing.prepareWithoutScreenRecord()
        try {
            processing.startDetection(ApplicationProvider.getApplicationContext());advanceTimeBy(59000);runCurrent();assertTrue(processing.isRunning())
            advanceTimeBy(2000);runCurrent();assertFalse(processing.isRunning());assertEquals(DetectorState.READY,engine.state.value)
        }finally{processing.stopScreenRecord();advanceUntilIdle()}
    }

}
