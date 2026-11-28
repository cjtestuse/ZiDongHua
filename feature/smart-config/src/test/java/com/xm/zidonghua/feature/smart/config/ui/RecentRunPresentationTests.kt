package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.ui.common.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,qualifiers="zh-rCN")
class RecentRunPresentationTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    @Test fun `timeout continuation and stop explain different actual behavior`() {
        val context=ApplicationProvider.getApplicationContext<Application>()
        assertTrue(runReason(context,DiagnosticReason.TIMEOUT,true).contains("按配置继续"))
        assertFalse(runReason(context,DiagnosticReason.TIMEOUT,false).contains("按配置继续"))
        assertTrue(runReason(context,DiagnosticReason.NO_CLICK_POSITION).contains("跳过"))
    }
    @Test fun `overall timeout means the run stopped and never claims continuation`() {
        val context=ApplicationProvider.getApplicationContext<Application>()
        assertFalse(runEndingReason(context,DiagnosticReason.TIMEOUT).contains("按配置继续"))
        assertTrue(runEndingReason(context,DiagnosticReason.USER_OR_CALLER_CANCELLED).contains("已停止"))
    }
    @Test fun `nested action locates enclosing editable group by id and ignores removed actions`() {
        val pause=Pause(id(3),id(2),"Pause",0,10)
        val nested=ConditionalActionGroup(id(4),id(2),"Branch",thenActions=listOf(pause))
        val outer=ConditionalActionGroup(id(5),id(2),"Outer",elseActions=listOf(nested))
        val rule=RuleEvent(id(2),id(1),"Rule",AND,listOf(outer))
        assertEquals(outer,rule.rootActionFor(3));assertNull(rule.rootActionFor(99))
    }
    @Test fun `edit request is explicit scene specific and consumed once`() {
        RunResultNavigation.request(1,2,3)
        assertNull(RunResultNavigation.take(4));assertNull(RunResultNavigation.take(1))
        RunResultNavigation.request(1,2,3)
        assertEquals(3L,RunResultNavigation.take(1)!!.actionId);assertNull(RunResultNavigation.take(1))
    }
}
