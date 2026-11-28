package com.xm.zidonghua.core.processing.tests

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.actions.AndroidActionExecutor
import com.xm.zidonghua.core.detection.DetectionResult
import com.xm.zidonghua.core.detection.ImageDetector
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.data.processor.ScenarioProcessor
import com.xm.zidonghua.core.processing.data.scaling.ScalingManager
import com.xm.zidonghua.core.processing.domain.SmartProcessingListener
import com.xm.zidonghua.core.processing.domain.trying.ScreenConditionTry
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class)
class LiveConditionPreviewTests {
    @Test fun `successful condition preview continues across hits until the user exits`() = runTest {
        val condition=ScreenCondition.Color(Identifier(databaseId=10),Identifier(databaseId=2),"Color",10,true,0,0,Rect(0,0,4,4))
        val preview=ScreenConditionTry(Scenario(Identifier(databaseId=1),"Preview",720),emptyList(),condition)
        val display=mockk<DisplayConfigManager>(relaxed=true) { every { displayConfig.sizePx } returns Point(4,4) }
        val scaling=ScalingManager(display).apply { startScaling(10000.0,preview.rules) }
        val detector=mockk<ImageDetector>(relaxed=true) { every { detectColor(any(),any(),any()) } returns DetectionResult(true,.99,Point(2,2),Point(4,4)) }
        val listener=mockk<SmartProcessingListener>(relaxed=true)
        var stops=0
        val processor=ScenarioProcessor(imageDetector=detector,scalingManager=scaling,randomize=false,rules=preview.rules,
            counters=emptyList(),bitmapSupplier={_,_,_->null},androidExecutor=mockk<AndroidActionExecutor>(relaxed=true),
            onStopRequested={stops++},progressListener=listener)
        val frame=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888)
        try {
            processor.onScenarioStart(ApplicationProvider.getApplicationContext())
            repeat(3) { assertTrue(processor.process(frame)) }
            assertEquals("Live preview must not finish after the first hit",0,stops)
            assertFalse(processor.processingState.areAllEventsDisabled())
            verify(exactly=3) { listener.onEventProcessingCompleted(any(),true,any()) }
        } finally { frame.recycle() }
    }
}
