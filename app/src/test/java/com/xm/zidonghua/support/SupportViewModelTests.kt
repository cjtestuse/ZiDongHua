package com.xm.zidonghua.support

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.core.settings.domain.RecordingAccess
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class SupportViewModelTests {
    private val enabled = MutableStateFlow(false)
    private val access = mockk<RecordingAccess> { every { this@mockk.enabled } returns this@SupportViewModelTests.enabled }
    private val models = mutableListOf<SupportViewModel>()
    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanup() { models.forEach { it.viewModelScope.cancel() }; Dispatchers.resetMain() }
    private fun model(saved: SavedStateHandle = SavedStateHandle()) = SupportViewModel(access, saved).also { models += it }

    @Test fun `support and gratitude reveal a gift without activating anything`() = runTest {
        val model = model()
        assertEquals(SupportStage.WELCOME, model.state.value.stage)
        model.activate(); runCurrent()
        model.continueJourney()
        assertEquals(SupportStage.THANKS, model.state.value.stage)
        model.activate(); runCurrent()
        model.continueJourney()
        assertEquals(SupportStage.GIFT, model.state.value.stage)
        assertFalse(model.state.value.enabled)
        coVerify(exactly = 0) { access.enable() }
        assertTrue(model.back()); assertTrue(model.back()); assertFalse(model.back())
        coVerify(exactly = 0) { access.enable() }
    }

    @Test fun `explicit activation persists once before showing success and ignores repeated taps`() = runTest {
        val completion = CompletableDeferred<Boolean>()
        coEvery { access.enable() } coAnswers { completion.await() }
        val model = model(); model.continueJourney(); model.continueJourney()
        model.activate(); model.activate(); runCurrent()
        assertTrue(model.state.value.saving)
        assertFalse(model.state.value.enabled)
        assertTrue(model.back())
        coVerify(exactly = 1) { access.enable() }
        completion.complete(true); runCurrent()
        assertTrue(model.state.value.enabled)
        assertFalse(model.state.value.saving)
        model.activate(); runCurrent()
        coVerify(exactly = 1) { access.enable() }
        assertFalse(model.back())
    }

    @Test fun `write failure stays at the unopened gift and can be retried`() = runTest {
        coEvery { access.enable() } returnsMany listOf(false, true)
        val model = model(); model.continueJourney(); model.continueJourney()
        model.activate(); runCurrent()
        assertTrue(model.state.value.failed)
        assertFalse(model.state.value.enabled)
        model.activate(); runCurrent()
        assertTrue(model.state.value.enabled)
        assertFalse(model.state.value.failed)
    }

    @Test fun `recreation restores the reveal position without granting access and enabled users skip the journey`() = runTest {
        val saved = SavedStateHandle()
        val first = model(saved); first.continueJourney(); first.continueJourney()
        val restored = model(saved)
        assertEquals(SupportStage.GIFT, restored.state.value.stage)
        assertFalse(restored.state.value.enabled)
        coVerify(exactly = 0) { access.enable() }
        enabled.value = true
        val returning = model()
        assertTrue(returning.state.value.enabled)
        assertEquals(SupportStage.GIFT, returning.state.value.stage)
    }
}
