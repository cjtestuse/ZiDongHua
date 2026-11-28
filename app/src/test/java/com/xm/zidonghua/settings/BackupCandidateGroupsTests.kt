package com.xm.zidonghua.settings

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.scenarios.groups.ScenarioGroupTarget
import com.xm.zidonghua.scenarios.groups.ScenarioGroupingRepository
import com.xm.zidonghua.scenarios.groups.isolatedPreferencesContext
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class BackupCandidateGroupsTests {
    @Test fun `export candidates use current typed group assignments including renamed and default groups`() = runBlocking {
        val context = isolatedPreferencesContext()
        val grouping = ScenarioGroupingRepository(context, Dispatchers.IO)
        val smart = ScenarioGroupTarget(42)
        val macro = ScenarioGroupTarget(44)
        grouping.assignGroup(smart, "Ordinary group")
        grouping.assignGroup(macro, "Macro group")
        val model = SettingsViewModel(
            mockk(relaxed = true),
            mockk<IRepository> {
                every { scenarioSummaries } returns flowOf(listOf(
                    ScenarioSummary(Identifier(databaseId = 42), "A ordinary", 500),
                    ScenarioSummary(Identifier(databaseId = 43), "C unassigned", 500),
                    ScenarioSummary(Identifier(databaseId = 44), "B recorded", 500),
                ))
            },
            mockk(), grouping, context,
        )
        assertEquals(listOf("Ordinary group", "Macro group", context.getString(R.string.default_group_name)),
            model.getBackupCandidates().map { it.groupName })
        grouping.renameGroup("Macro group", "Renamed macro group")
        assertEquals("Renamed macro group", model.getBackupCandidates()[1].groupName)
        assertEquals("Ordinary group", model.getBackupCandidates()[0].groupName)
    }
}
