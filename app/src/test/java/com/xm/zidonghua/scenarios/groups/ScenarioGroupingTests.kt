package com.xm.zidonghua.scenarios.groups

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

internal fun isolatedPreferencesContext(): Context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Application>()) {
    private val directory = kotlin.io.path.createTempDirectory("scenario-groups-").toFile()
    override fun getFilesDir(): File = directory
    override fun getApplicationContext(): Context = this
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ScenarioGroupingTests {
    private lateinit var repository: ScenarioGroupingRepository
    private lateinit var context: Context
    private val macro = ScenarioGroupTarget(44)
    private val smart = ScenarioGroupTarget(42)

    @Before fun setup() {
        context = isolatedPreferencesContext()
        repository = ScenarioGroupingRepository(context, Dispatchers.IO)
    }

    @Test fun `names normalize and reject empty duplicate and long values`() = runBlocking {
        assertEquals(ScenarioGroupSaveResult.SUCCESS, repository.createGroup("  Work   tasks  "))
        assertEquals(listOf("Work tasks"), repository.groups.first())
        assertEquals(ScenarioGroupSaveResult.DUPLICATE_NAME, repository.createGroup("work tasks"))
        assertEquals(ScenarioGroupSaveResult.EMPTY_NAME, repository.createGroup(" \n "))
        assertEquals(ScenarioGroupSaveResult.TOO_LONG, repository.createGroup("x".repeat(25)))
    }

    @Test fun `scene assignments remain independent when one is removed`() = runBlocking {
        repository.assignGroup(macro, "Recorded")
        repository.assignGroup(smart, "Smart")
        assertEquals("Recorded", repository.assignments.first()[macro.toStorageKey()])
        assertEquals("Smart", repository.assignments.first()[smart.toStorageKey()])
        repository.removeAssignment(macro)
        assertNull(repository.assignments.first()[macro.toStorageKey()])
        assertEquals("Smart", repository.assignments.first()[smart.toStorageKey()])
    }

    @Test fun `rename transfers both selection and assignments with case only change`() = runBlocking {
        repository.assignGroup(smart, "Work")
        repository.selectFilter(ScenarioGroupFilter.Group("Work"))
        assertEquals(ScenarioGroupSaveResult.SUCCESS, repository.renameGroup("Work", "WORK"))
        assertEquals(ScenarioGroupFilter.Group("WORK"), repository.selectedFilter.first())
        assertEquals("WORK", repository.assignments.first()[smart.toStorageKey()])
        assertEquals(ScenarioGroupSaveResult.SUCCESS, repository.renameGroup("WORK", "New group"))
        assertEquals(listOf("New group"), repository.groups.first())
        assertEquals(ScenarioGroupFilter.Group("New group"), repository.selectedFilter.first())
        assertEquals("New group", repository.assignments.first()[smart.toStorageKey()])
    }

    @Test fun `duplicate rename is atomic`() = runBlocking {
        repository.assignGroup(smart, "A")
        repository.createGroup("B")
        assertEquals(ScenarioGroupSaveResult.DUPLICATE_NAME, repository.renameGroup("A", "b"))
        assertEquals(listOf("A", "B"), repository.groups.first())
        assertEquals("A", repository.assignments.first()[smart.toStorageKey()])
    }

    @Test fun `delete reassigns to alphabetic remaining group and resets selection`() = runBlocking {
        repository.assignGroup(smart, "Delete")
        repository.createGroup("Z")
        repository.createGroup("a")
        repository.selectFilter(ScenarioGroupFilter.Group("Delete"))
        repository.deleteGroup("Delete")
        assertEquals("a", repository.assignments.first()[smart.toStorageKey()])
        assertEquals(listOf("a", context.getString(R.string.default_group_name), "Z"), repository.groups.first())
        assertEquals(ScenarioGroupFilter.Group(context.getString(R.string.default_group_name)), repository.selectedFilter.first())
    }

    @Test fun `last group deletion retains scenes under default group`() = runBlocking {
        repository.assignGroup(smart, "Only group")
        repository.deleteGroup("Only group")
        val default = context.getString(R.string.default_group_name)
        assertEquals(default, repository.assignments.first()[smart.toStorageKey()])
        assertEquals(listOf(default), repository.groups.first())
        withTimeout(5000) {
            val persisted = File(context.filesDir, "datastore/scenario_grouping.preferences_pb")
            assertTrue(persisted.exists())
            assertTrue(persisted.length() > 0)
        }
    }
    @Test fun `backup merge keeps existing groups and applies only fresh typed keys`() = runBlocking {
        val store = repository
        store.createGroup("Existing")
        store.assignGroup(ScenarioGroupTarget(1),"Existing")
        store.restore(com.xm.zidonghua.feature.backup.data.BackupGroups(
            listOf("existing","New"),mapOf("scene:1" to "existing","scene:2" to "New")),
            mapOf("scene:1" to "scene:40","scene:2" to "scene:50"))
        val snapshot=store.snapshot()
        assertEquals("Existing",snapshot.assignments["scene:1"])
        assertEquals("Existing",snapshot.assignments["scene:40"])
        assertEquals("New",snapshot.assignments["scene:50"])
        assertFalse("existing" in snapshot.names)
    }

}
