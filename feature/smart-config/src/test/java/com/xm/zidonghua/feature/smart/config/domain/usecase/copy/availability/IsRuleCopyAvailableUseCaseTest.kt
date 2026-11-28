/*
 * Copyright (C) 2026 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.feature.smart.config.domain.usecase.copy.availability

import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.model.EditedListState
import com.xm.zidonghua.feature.smart.config.domain.model.IEditionState

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IsScreenEventCopyAvailableUseCaseTest {

    private val editedScreenEventsStateFlow = MutableStateFlow(
        EditedListState<RuleEvent>(value = null, itemValidity = emptyList(), hasChanged = false, canBeSaved = false)
    )
    private val rulesCountFlow = MutableStateFlow(0)

    private val mockEditionState: IEditionState = mockk()
    private val mockEditionRepository: EditionRepository = mockk {
        every { editionState } returns mockEditionState
    }
    private val mockSmartRepository: IRepository = mockk()

    private lateinit var useCase: IsRuleCopyAvailableUseCase

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        every { mockEditionState.editedRulesState } returns editedScreenEventsStateFlow
        every { mockSmartRepository.rulesCount } returns rulesCountFlow
        useCase = IsRuleCopyAvailableUseCase(
            dispatcherIo = UnconfinedTestDispatcher(),
            editionRepository = mockEditionRepository,
            smartRepository = mockSmartRepository,
        )
    }

    @Test
    fun `no edited events and no db events returns false`() = runTest {
        mockEditedEvents(emptyList())
        mockEventsCount(0)

        assertFalse(useCase().first())
    }

    @Test
    fun `edited events exist returns true`() = runTest {
        mockEditedEvents(listOf(mockk(relaxed = true)))
        mockEventsCount(0)

        assertTrue(useCase().first())
    }

    @Test
    fun `database events exist returns true`() = runTest {
        mockEditedEvents(emptyList())
        mockEventsCount(3)

        assertTrue(useCase().first())
    }

    @Test
    fun `both edited and database events exist returns true`() = runTest {
        mockEditedEvents(listOf(mockk(relaxed = true)))
        mockEventsCount(2)

        assertTrue(useCase().first())
    }

    @Test
    fun `null edited events list returns false when db is empty`() = runTest {
        editedScreenEventsStateFlow.value = EditedListState(value = null, itemValidity = emptyList(), hasChanged = false, canBeSaved = false)
        mockEventsCount(0)

        assertFalse(useCase().first())
    }

    // region helpers

    private fun mockEditedEvents(events: List<RuleEvent>) {
        editedScreenEventsStateFlow.value = EditedListState(
            value = events,
            itemValidity = List(events.size) { true },
            hasChanged = false,
            canBeSaved = true,
        )
    }

    private fun mockEventsCount(count: Int) {
        rulesCountFlow.value = count
    }

    // endregion
}
