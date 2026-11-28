package com.xm.zidonghua.feature.smart.config.ui.intent

import android.content.ComponentName
import android.content.Intent as AndroidIntent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Intent
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.model.*
import com.xm.zidonghua.feature.smart.config.ui.action.intent.IntentViewModel
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class IntentLaunchConfigurationTests {
    private val id = Identifier(databaseId = 1)
    private val target = ComponentName("test.launcher", "test.launcher.Icon")
    private val draft = Intent(id, id, "Launch", 0, true, true, "test.OLD", target, 0)
    private val state = mockk<IEditionState>(relaxed = true) {
        every { editedActionState } returns MutableStateFlow(EditedElementState<Action>(draft, true, true))
        every { getEditedAction<Intent>() } returns draft
    }
    private val edition = mockk<EditionRepository>(relaxed = true) {
        every { editionState } returns state
        every { isEditingAction } returns flowOf(true)
    }

    @Test fun `selecting an app stores launcher flags without clearing its current task`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            IntentViewModel(ApplicationProvider.getApplicationContext(), edition).setActivitySelected(target)
            val saved = slot<Intent>()
            verify { edition.updateEditedAction(capture(saved)) }
            assertFalse(saved.captured.isBroadcast)
            assertEquals(AndroidIntent.ACTION_MAIN, saved.captured.intentAction)
            assertEquals(AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED, saved.captured.flags)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `returning to ordinary configuration normalizes previous advanced fields`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            IntentViewModel(ApplicationProvider.getApplicationContext(), edition).setIsAdvancedConfiguration(false)
            val saved = slot<Intent>()
            verify { edition.updateEditedAction(capture(saved)) }
            assertEquals(false, saved.captured.isAdvanced)
            assertFalse(saved.captured.isBroadcast)
            assertEquals(AndroidIntent.ACTION_MAIN, saved.captured.intentAction)
            assertEquals(AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED, saved.captured.flags)
        } finally { Dispatchers.resetMain() }
    }
}
