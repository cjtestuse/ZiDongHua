package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.graphics.Point
import android.view.LayoutInflater
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.domain.timing.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeActionTimingHintBinding
import com.xm.zidonghua.feature.smart.config.domain.*
import com.xm.zidonghua.feature.smart.config.ui.action.brief.*
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,qualifiers="zh-rCN")
class ActionTimingHintTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    @Test fun `rule and action pages observe the same complete result and continuous decision`()=runTest {
        val app=ApplicationProvider.getApplicationContext<Application>().apply{setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme)}
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        val click=Click(id(3),id(2),"Click",0,40,Click.PositionType.USER_SELECTED,Point(10,10))
        val rule=RuleEvent(id(2),id(1),"Rule",AND,listOf(click,click.copy(id=id(4),priority=1)))
        val scene=TimingScene(Scenario(id(1),"Scene",720),listOf(rule))
        val workspace=TimingWorkspace(mockk<IRepository>(relaxed=true),{scene},{},{id(99)},dispatcher,dispatcher,dispatcher)
        val edition=mockk<EditionRepository>(relaxed=true){every{timingWorkspace} returns workspace;every{editionState.getEditedEvent()} returns rule}
        val overlay=mockk<BaseOverlay>(relaxed=true)
        val lifecycle=LifecycleRegistry.createUnsafe(overlay);every{overlay.lifecycle} returns lifecycle
        try {
            workspace.start(emptyFlow());lifecycle.currentState=Lifecycle.State.RESUMED
            val rules=IncludeActionTimingHintBinding.inflate(LayoutInflater.from(app))
            val actions=IncludeActionTimingHintBinding.inflate(LayoutInflater.from(app))
            ActionTimingHint(rules,overlay,{it()},sceneMode=true,edition=edition).render()
            ActionTimingHint(actions,overlay,{it()},edition=edition).render()
            advanceUntilIdle()
            assertEquals(View.VISIBLE,rules.root.visibility)
            assertTrue(rules.timingGapTitle.text.toString().contains("1"))
            assertTrue(actions.timingGapTitle.text.toString().contains("1"))
            val result=workspace.result.value!!;workspace.keepContinuous(result.report.revision,result.pending.single().key)
            advanceUntilIdle()
            assertEquals(View.GONE,rules.root.visibility)
            assertEquals(View.GONE,actions.root.visibility)
            assertEquals("",rules.timingGapTitle.text.toString())
            workspace.reviewAgain(result.report.revision,result.pending.single().key)
            advanceUntilIdle()
            assertEquals(View.VISIBLE,rules.root.visibility)
            assertEquals(View.VISIBLE,actions.root.visibility)
            assertEquals("查看全部",rules.timingViewAll.text.toString())
        } finally {lifecycle.currentState=Lifecycle.State.DESTROYED;workspace.stop();Dispatchers.resetMain()}
    }
    @Test fun `every analysis reason has a readable title and explanation`() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        TimingReason.entries.forEach { reason ->
            assertTrue(app.getString(timingTitle(reason)).isNotBlank())
            assertTrue(app.getString(timingExplanation(reason)).length>8)
        }
        assertTrue(app.getString(R.string.timing_review_rule_condition_may_skip_body).contains("跳过"))
        assertTrue(app.getString(R.string.timing_review_stale_position_body).contains("等待不会刷新"))
    }
    @Test fun `locating a call inside a branch preserves its enclosing editor address`() {
        val branch=TimingBranch(id(20),true)
        val child=TimingPlace(id(9),id(10),id(11),calls=listOf(TimingCall(id(1),id(2),id(3),branch)))
        assertEquals(TimingPlace(id(1),id(2),id(3),branch),child.rootPlace())
    }

    @Test fun `zero pending in the current rule hides the notice even with evidence or other rule issues`()=runTest {
        val app=ApplicationProvider.getApplicationContext<Application>().apply{setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme)}
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        val click=Click(id(3),id(2),"Click",0,40,Click.PositionType.USER_SELECTED,Point(10,10))
        val first=RuleEvent(id(2),id(1),"First",AND,listOf(click,Pause(id(5),id(2),"Wait",1,500),click.copy(id=id(4),priority=2)))
        val second=RuleEvent(id(6),id(1),"Second",AND,listOf(click.copy(id=id(7),eventId=id(6))),priority=1)
        var draft=TimingScene(Scenario(id(1),"Scene",720),listOf(first,second))
        val workspace=TimingWorkspace(mockk<IRepository>(relaxed=true),{draft},{draft=it},{id(99)},dispatcher,dispatcher,dispatcher)
        val edition=mockk<EditionRepository>(relaxed=true){every{timingWorkspace} returns workspace;every{editionState.getEditedEvent()} returns first}
        val overlay=mockk<BaseOverlay>(relaxed=true);val lifecycle=LifecycleRegistry.createUnsafe(overlay)
        every{overlay.lifecycle} returns lifecycle
        try {
            workspace.start(emptyFlow());lifecycle.currentState=Lifecycle.State.RESUMED
            val global=IncludeActionTimingHintBinding.inflate(LayoutInflater.from(app))
            val local=IncludeActionTimingHintBinding.inflate(LayoutInflater.from(app))
            ActionTimingHint(global,overlay,{it()},sceneMode=true,edition=edition)
            ActionTimingHint(local,overlay,{it()},edition=edition)
            advanceUntilIdle()
            assertEquals(View.VISIBLE,global.root.visibility);assertEquals(View.GONE,local.root.visibility)
            assertEquals(1,workspace.result.value!!.pending.size)
            assertTrue(workspace.result.value!!.report.findings.any{it.level==TimingLevel.INFORMATION})
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(global.timingGapTitle.currentTextColor,
                global.timingNotice.cardBackgroundColor.defaultColor)>=4.5)
            assertNotEquals(com.google.android.material.color.MaterialColors.getColor(global.root,androidx.appcompat.R.attr.colorPrimary),global.timingGapTitle.currentTextColor)
            // With only a guarded path remaining, the entire notice and its padding disappear.
            draft=draft.copy(rules=listOf(first));workspace.refresh();advanceUntilIdle()
            assertEquals(View.GONE,global.root.visibility);assertEquals(View.GONE,local.root.visibility)
            assertEquals("",global.timingGapTitle.text.toString())
            // Missing configuration has a distinct error palette, not the advisory warning color.
            draft=draft.copy(rules=listOf(first.copy(actions=listOf(click.copy(position=null)))))
            workspace.refresh();advanceUntilIdle()
            assertEquals(View.VISIBLE,global.root.visibility)
            assertEquals(com.google.android.material.color.MaterialColors.getColor(global.root,com.google.android.material.R.attr.colorErrorContainer),
                global.timingNotice.cardBackgroundColor.defaultColor)
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(global.timingGapTitle.currentTextColor,
                global.timingNotice.cardBackgroundColor.defaultColor)>=4.5)
        } finally {lifecycle.currentState=Lifecycle.State.DESTROYED;workspace.stop();Dispatchers.resetMain()}
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `warning content and action remain aligned at narrow widths and large font sizes`() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        for(width in listOf(248,320,400)) for(font in listOf(1f,1.5f,2f)) {
            val config=android.content.res.Configuration(app.resources.configuration).apply{fontScale=font}
            val context=android.view.ContextThemeWrapper(app.createConfigurationContext(config),com.xm.zidonghua.core.ui.R.style.AppTheme)
            val b=IncludeActionTimingHintBinding.inflate(LayoutInflater.from(context));b.root.visibility=View.VISIBLE
            b.timingGapTitle.text="等待检查：12 处待确认"
            val scale=context.resources.displayMetrics.density
            b.root.measure(View.MeasureSpec.makeMeasureSpec((width*scale).toInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            b.root.layout(0,0,b.root.measuredWidth,b.root.measuredHeight)
            fun rect(v:View)=android.graphics.Rect(0,0,v.width,v.height).also{b.root.offsetDescendantRectToMyCoords(v,it)}
            val title=rect(b.timingGapTitle);val action=rect(b.timingViewAll);val icon=rect(b.timingWarning)
            assertTrue("title/action overlap: $width / $font",title.right<=action.left)
            assertTrue(icon.right<=title.left)
            assertTrue(action.width()>=48*scale && action.height()>=48*scale)
            assertTrue(action.bottom<=b.root.height && title.bottom<=b.root.height)
            assertTrue(b.timingGapTitle.layout.lineCount>0)
            for(line in 0 until b.timingGapTitle.layout.lineCount) assertEquals(0,b.timingGapTitle.layout.getEllipsisCount(line))
        }
    }

}
