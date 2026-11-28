package com.xm.zidonghua.recording.shizuku

import org.junit.Assert.*
import org.junit.Test

class RecordingSelfTestTests {
    private fun newTest() = RecordingSelfTest(SelfTestPoint(100f,200f),SelfTestPoint(100f,500f),SelfTestPoint(800f,500f),40f,12f).also { it.begin(1000) }
    private fun tap(time: Long = 1100, x: Float = 100f, y: Float = 200f) = listOf(
        SelfTestSample(time,0,SelfTestPoint(x,y)),SelfTestSample(time+50,1,SelfTestPoint(x,y)),
    )
    private fun swipe(time: Long = 1300) = listOf(
        SelfTestSample(time,0,SelfTestPoint(100f,500f)),SelfTestSample(time+100,2,SelfTestPoint(400f,500f)),
        SelfTestSample(time+200,1,SelfTestPoint(800f,500f)),
    )
    private fun tapPassed(test: RecordingSelfTest) { tap().forEach(test::onLocal);tap().forEach(test::onRecorded);assertEquals(SelfTestStage.SWIPE,test.stage) }

    @Test fun `both actual and captured gestures are required and either can arrive first`() {
        for (recordedFirst in listOf(false,true)) {
            val test = newTest()
            for (gesture in listOf(tap(),swipe())) {
                if (recordedFirst) { gesture.forEach(test::onRecorded);gesture.forEach(test::onLocal) }
                else { gesture.forEach(test::onLocal);gesture.forEach(test::onRecorded) }
            }
            finishMultiTest(test)
            assertEquals(SelfTestStage.PASSED,test.stage)
            assertFalse(test.waitingForCapture)
        }
    }

    @Test fun `local screen input alone never passes and missing capture is explicit`() {
        val test = newTest();tap().forEach(test::onLocal)
        assertTrue(test.waitingForCapture);assertEquals(SelfTestStage.TAP,test.stage)
        test.captureTimedOut();assertEquals(SelfTestFailure.NO_CAPTURE,test.failure)
        swipe().forEach(test::onRecorded);assertEquals(SelfTestStage.FAILED,test.stage)
    }

    @Test fun `recorded events without normal application response never advance`() {
        val test = newTest();tap().forEach(test::onRecorded);swipe().forEach(test::onRecorded)
        assertEquals(SelfTestStage.TAP,test.stage);assertFalse(test.waitingForCapture)
    }

    @Test fun `coordinate offset rejects otherwise matching click`() {
        val test = newTest();tap().forEach(test::onLocal);tap(x=180f).forEach(test::onRecorded)
        assertEquals(SelfTestFailure.COORDINATES,test.failure)
    }

    @Test fun `swipe path deviation rejects matching start and end coordinates`() {
        val test = newTest();tapPassed(test);swipe().forEach(test::onLocal)
        val wrong = swipe().toMutableList();wrong[1]=wrong[1].copy(point=SelfTestPoint(400f,800f));wrong.forEach(test::onRecorded)
        assertEquals(SelfTestFailure.COORDINATES,test.failure)
    }

    @Test fun `resampled intermediate points on the same path remain valid`() {
        val test = newTest();tapPassed(test);swipe().forEach(test::onLocal)
        val captured = listOf(swipe()[0],SelfTestSample(1350,2,SelfTestPoint(250f,500f)),SelfTestSample(1450,2,SelfTestPoint(600f,500f)),swipe()[2])
        captured.forEach(test::onRecorded);assertEquals(SelfTestStage.PINCH,test.stage);finishMultiTest(test);assertEquals(SelfTestStage.PASSED,test.stage)
    }

    @Test fun `tap and swipe allow a small spatial and time sampling difference`() {
        val test = newTest()
        for (gesture in listOf(tap(),swipe())) {
            gesture.forEach(test::onLocal)
            gesture.map { it.copy(timeMs=it.timeMs+5,point=SelfTestPoint(it.point.x+3,it.point.y+4)) }.forEach(test::onRecorded)
        }
        finishMultiTest(test)
        assertEquals(SelfTestStage.PASSED,test.stage)
    }

    @Test fun `incorrect timestamp clock is distinguished from no capture`() {
        val test = newTest();tap().forEach(test::onLocal);tap(time=100_000).forEach(test::onRecorded)
        test.captureTimedOut();assertEquals(SelfTestFailure.TIMING,test.failure)
    }

    @Test fun `matching down with incorrectly timed release fails`() {
        val test = newTest();tap().forEach(test::onLocal)
        listOf(tap()[0],tap()[1].copy(timeMs=1500)).forEach(test::onRecorded)
        assertEquals(SelfTestFailure.TIMING,test.failure)
    }

    @Test fun `a swipe captured only as down and up is incomplete`() {
        val test = newTest();tapPassed(test);swipe().forEach(test::onLocal)
        listOf(swipe().first(),swipe().last()).forEach(test::onRecorded)
        assertEquals(SelfTestFailure.INCOMPLETE_GESTURE,test.failure)
    }

    @Test fun `touching away from the target requests another attempt without falsely failing`() {
        val test = newTest();tap(x=700f).forEach(test::onLocal);tap(x=700f).forEach(test::onRecorded)
        assertTrue(test.needsGestureRetry);assertFalse(test.waitingForCapture)
        tap(time=1200).forEach(test::onLocal);tap(time=1200).forEach(test::onRecorded)
        assertEquals(SelfTestStage.SWIPE,test.stage)
    }

    @Test fun `a reverse swipe or a tap at the end is not accepted as instructed swipe`() {
        val test = newTest();tapPassed(test)
        swipe().reversed().mapIndexed { index, sample -> sample.copy(timeMs=1300+100L*index,action=if (index==0) 0 else if(index==2) 1 else 2) }.forEach(test::onLocal)
        assertTrue(test.needsGestureRetry);assertFalse(test.waitingForCapture)
        tap(time=1600,x=800f,y=500f).forEach(test::onLocal);assertFalse(test.waitingForCapture)
    }

    @Test fun `cancelled or multi finger gesture cannot be completed by a later up`() {
        val test = newTest();test.onLocal(tap()[0]);test.onLocal(tap()[0].copy(action=3,timeMs=1110));test.onLocal(tap()[1])
        assertFalse(test.waitingForCapture);assertTrue(test.needsGestureRetry)
        tap(time=1200).forEach(test::onLocal);tap(time=1200).forEach(test::onRecorded)
        assertEquals(SelfTestStage.SWIPE,test.stage)
    }

    @Test fun `warmup touch preceding test start is excluded even if delivered late`() {
        val test = newTest();tap(time=950).forEach(test::onRecorded)
        tap().forEach(test::onLocal);assertEquals(SelfTestStage.TAP,test.stage)
        tap().forEach(test::onRecorded);assertEquals(SelfTestStage.SWIPE,test.stage)
    }

    @Test fun `recorded gesture cancellation cannot pass even after local input completes`() {
        val test = newTest();tap().forEach(test::onLocal);test.onRecorded(tap()[0]);test.onRecorded(tap()[1].copy(action=3))
        test.captureTimedOut();assertEquals(SelfTestFailure.NO_CAPTURE,test.failure)
    }

    @Test fun `earlier unrelated completed gesture cannot match a fresh touch`() {
        val test = newTest();tap(time=1040,x=900f).forEach(test::onRecorded)
        tap().forEach(test::onLocal);assertTrue(test.waitingForCapture)
        tap().forEach(test::onRecorded);assertEquals(SelfTestStage.SWIPE,test.stage)
    }

    @Test fun `four stages required and dropped second finger never passes`() {
        val test = newTest();tapPassed(test);swipe().forEach { test.onLocal(it); test.onRecorded(it) }
        assertEquals(SelfTestStage.PINCH,test.stage)
        val samples = multiSamples(test,SelfTestStage.PINCH,2000)
        samples.forEach(test::onLocal)
        samples.filter { it.action and 255 in listOf(0,2,1) }.map { it.copy(action=it.action and 255,pointers=null) }.forEach(test::onRecorded)
        assertEquals(SelfTestFailure.INCOMPLETE_GESTURE,test.failure)
    }
    @Test fun `hold keeps left contact across two independently released right contacts`() {
        val test = newTest();tapPassed(test);swipe().forEach { test.onLocal(it); test.onRecorded(it) }
        multiSamples(test,SelfTestStage.PINCH,2000).forEach { test.onLocal(it);test.onRecorded(it) }
        assertEquals(SelfTestStage.HOLD,test.stage)
        val samples = multiSamples(test,SelfTestStage.HOLD,3000)
        samples.forEach(test::onRecorded);samples.forEach(test::onLocal)
        assertEquals(SelfTestStage.PASSED,test.stage)
    }
    @Test fun `completed test ignores later input and timeout`() {
        val test = newTest();tapPassed(test);swipe().forEach(test::onLocal);swipe().forEach(test::onRecorded)
        finishMultiTest(test)
        test.captureTimedOut();tap(time=4600,x=900f).forEach(test::onLocal)
        assertEquals(SelfTestStage.PASSED,test.stage);assertNull(test.failure)
    }
}
