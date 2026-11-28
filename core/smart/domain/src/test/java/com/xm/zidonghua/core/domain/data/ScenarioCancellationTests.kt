package com.xm.zidonghua.core.domain.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ScenarioCancellationTests {
    @Test fun `cancelled scenario insertion is propagated instead of returning null`() = cancellationCase(false)
    @Test fun `cancelled scenario update is propagated instead of returning false`() = cancellationCase(true)

    private fun cancellationCase(update: Boolean) = runTest {
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), ClickDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val source = ScenarioDataSource(database)
            val scenario = Scenario(id = Identifier(databaseId = 1L), name = "Test", detectionQuality = 1000)
            var propagated = false
            var returned = false
            launch(start = CoroutineStart.UNDISPATCHED) {
                cancel()
                try {
                    if (update) source.updateScenario(scenario, emptyList(), emptyList()) { }
                    else source.addCompleteScenario(scenario, emptyList(), emptyList()) { }
                    returned = true
                } catch (_: CancellationException) { propagated = true }
            }.join()
            assertTrue("Cancellation must reach the caller", propagated)
            assertFalse("Cancelled writes must not be reported as ordinary results", returned)
        } finally { database.close() }
    }
}
