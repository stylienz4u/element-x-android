/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.login.impl.localserver

import androidx.lifecycle.Lifecycle
import app.cash.turbine.ReceiveTurbine
import com.google.common.truth.Truth.assertThat
import io.element.android.features.enterprise.test.FakeEnterpriseService
import io.element.android.features.login.impl.localnetwork.LocalNetworkPermissionGate
import io.element.android.libraries.permissions.api.localnetwork.LocalNetworkPermissionDialog
import io.element.android.libraries.permissions.test.FakeLocalNetworkPermissionAdvisor
import io.element.android.libraries.permissions.test.FakePermissionsPresenter
import io.element.android.libraries.permissions.test.FakePermissionsPresenterFactory
import io.element.android.tests.testutils.FakeLifecycleOwner
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.testWithLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class LocalServersPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    private val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)

    // flowWithLifecycle needs the main dispatcher
    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `present - nothing found, then a server is found, then it disappears`() = runTest {
        val search = MutableStateFlow<LocalServerSearch>(LocalServerSearch.Results(emptyList()))
        createLocalServersPresenter(FakeLocalServerFinder(search)).testWithLifecycleOwner(lifecycleOwner) {
            assertThat(awaitItem().content).isEqualTo(LocalServersContent.Hidden)
            awaitContent(LocalServersContent.Searching)
            awaitContent(LocalServersContent.NothingFound)
            search.value = LocalServerSearch.Results(listOf(aLocalServer()))
            awaitContent(aLocalServersContentFound())
            search.value = LocalServerSearch.Results(emptyList())
            awaitContent(LocalServersContent.Searching)
            awaitContent(LocalServersContent.NothingFound)
        }
    }

    @Test
    fun `present - not on Wi-Fi`() = runTest {
        createLocalServersPresenter(FakeLocalServerFinder(MutableStateFlow(LocalServerSearch.NotOnWifi))).testWithLifecycleOwner(lifecycleOwner) {
            assertThat(awaitItem().content).isEqualTo(LocalServersContent.Hidden)
            awaitContent(LocalServersContent.NotOnWifi)
        }
    }

    @Test
    fun `present - the search stops in background`() = runTest {
        val search = MutableStateFlow<LocalServerSearch>(LocalServerSearch.NotOnWifi)
        createLocalServersPresenter(FakeLocalServerFinder(search)).testWithLifecycleOwner(lifecycleOwner) {
            awaitContent(LocalServersContent.NotOnWifi)
            lifecycleOwner.givenState(Lifecycle.State.CREATED)
            testScheduler.runCurrent()
            assertThat(search.subscriptionCount.value).isEqualTo(0)
            lifecycleOwner.givenState(Lifecycle.State.RESUMED)
            testScheduler.runCurrent()
            assertThat(search.subscriptionCount.value).isEqualTo(1)
        }
    }

    @Test
    fun `present - the user can not choose a server when the allowed ones are configured`() = runTest {
        val finder = FakeLocalServerFinder(MutableStateFlow(LocalServerSearch.Results(listOf(aLocalServer()))))
        createLocalServersPresenter(finder, isAnyAccountProviderAllowed = false).testWithLifecycleOwner(lifecycleOwner) {
            assertThat(awaitItem().content).isEqualTo(LocalServersContent.Hidden)
            testScheduler.runCurrent()
            expectNoEvents()
            assertThat(finder.searchCount).isEqualTo(0)
        }
    }

    @Test
    fun `present - the search waits for the permission when it is needed`() = runTest {
        val finder = FakeLocalServerFinder(MutableStateFlow(LocalServerSearch.Results(listOf(aLocalServer()))))
        val permissionsPresenter = FakePermissionsPresenter()
        createLocalServersPresenter(finder, isPermissionNeeded = true, permissionsPresenter).testWithLifecycleOwner(lifecycleOwner) {
            val state = awaitContent(LocalServersContent.SearchOnDemand)
            // Nothing is asked until the user wants to search
            assertThat(state.localNetworkPermissionDialog).isEqualTo(LocalNetworkPermissionDialog.None)
            state.eventSink(LocalServersEvent.Search)
            assertThat(awaitItem().localNetworkPermissionDialog).isEqualTo(LocalNetworkPermissionDialog.Rationale)
            assertThat(finder.searchCount).isEqualTo(0)
            permissionsPresenter.setPermissionGranted()
            val last = consumeItemsUntilPredicate { it.content != LocalServersContent.SearchOnDemand }.last()
            assertThat(last.content).isEqualTo(aLocalServersContentFound())
            assertThat(last.localNetworkPermissionDialog).isEqualTo(LocalNetworkPermissionDialog.None)
        }
    }

    @Test
    fun `present - refusing the permission leaves the search available`() = runTest {
        val finder = FakeLocalServerFinder(MutableStateFlow(LocalServerSearch.NotOnWifi))
        createLocalServersPresenter(finder, isPermissionNeeded = true).testWithLifecycleOwner(lifecycleOwner) {
            awaitContent(LocalServersContent.SearchOnDemand).eventSink(LocalServersEvent.Search)
            consumeItemsUntilPredicate { it.localNetworkPermissionDialog == LocalNetworkPermissionDialog.Rationale }.last()
                .eventSink(LocalServersEvent.DismissLocalNetworkPermission)
            val state = consumeItemsUntilPredicate { it.localNetworkPermissionDialog == LocalNetworkPermissionDialog.None }.last()
            assertThat(state.content).isEqualTo(LocalServersContent.SearchOnDemand)
            assertThat(finder.searchCount).isEqualTo(0)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private suspend fun ReceiveTurbine<LocalServersState>.awaitContent(content: LocalServersContent): LocalServersState {
        return consumeItemsUntilPredicate { it.content == content }.last()
    }

    private fun createLocalServersPresenter(
        localServerFinder: LocalServerFinder,
        isPermissionNeeded: Boolean = false,
        permissionsPresenter: FakePermissionsPresenter = FakePermissionsPresenter(),
        isAnyAccountProviderAllowed: Boolean = true,
    ): LocalServersPresenter {
        val advisor = FakeLocalNetworkPermissionAdvisor(shouldPrompt = isPermissionNeeded)
        return LocalServersPresenter(
            localServerFinder = localServerFinder,
            enterpriseService = FakeEnterpriseService(
                accountProviderAllowListResult = { emptyList() },
                canConnectToAnyAccountProviderResult = { isAnyAccountProviderAllowed },
            ),
            localNetworkPermissionAdvisor = advisor,
            localNetworkPermissionGate = LocalNetworkPermissionGate(
                advisor = advisor,
                permissionsPresenterFactory = FakePermissionsPresenterFactory(permissionsPresenter),
            ),
        )
    }
}
