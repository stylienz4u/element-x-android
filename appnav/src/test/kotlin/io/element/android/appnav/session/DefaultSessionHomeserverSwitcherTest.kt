/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.appnav.session

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.migration.test.FakeAppMigrationRunner
import io.element.android.features.networkmonitor.test.FakeNetworkMonitor
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.auth.FakeMatrixAuthenticationService
import io.element.android.libraries.matrix.test.sync.FakeSyncService
import io.element.android.libraries.matrixmedia.test.FakeImageLoaderHolder
import io.element.android.libraries.preferences.test.FakeSessionPreferencesStoreFactory
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.services.analytics.test.FakeAnalyticsService
import io.element.android.services.appnavstate.test.FakeActiveRoomsHolder
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.tests.testutils.lambda.lambdaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

private const val OLD_URL = "http://192.168.1.5:8008/"
private const val NEW_URL = "http://192.168.1.9:8008/"

/**
 * The sync is never started, because the dispatcher never runs anything.
 */
private object IdleSyncOrchestratorFactory : SyncOrchestrator.Factory {
    private val dispatcher = StandardTestDispatcher()

    override fun create(matrixClient: MatrixClient, sessionCoroutineScope: CoroutineScope) = SyncOrchestrator(
        matrixClient = matrixClient,
        sessionCoroutineScope = sessionCoroutineScope,
        appForegroundStateService = FakeAppForegroundStateService(),
        networkMonitor = FakeNetworkMonitor(),
        dispatchers = CoroutineDispatchers(io = dispatcher, computation = dispatcher, main = dispatcher),
        analyticsService = FakeAnalyticsService(),
    )
}

class DefaultSessionHomeserverSwitcherTest {
    private val events = mutableListOf<String>()
    private val sessionStore = InMemorySessionStore(
        listOf(
            aSessionData(sessionId = A_SESSION_ID.value, homeserverUrl = OLD_URL, accessToken = "token", isTokenValid = true),
            aSessionData(sessionId = A_SESSION_ID_2.value, homeserverUrl = OLD_URL, isTokenValid = true),
        )
    )
    private var restoreResult: (SessionId) -> Result<FakeMatrixClient> = { Result.success(aClient(it)) }
    private val matrixSessionCache = MatrixSessionCache(
        authenticationService = FakeMatrixAuthenticationService(matrixClientResult = { sessionId ->
            val url = runBlocking { sessionStore.getSession(sessionId.value) }?.homeserverUrl
            events.add("restore with $url")
            restoreResult(sessionId)
        }),
        syncOrchestratorFactory = IdleSyncOrchestratorFactory,
        analyticsService = FakeAnalyticsService(),
        appMigrationRunner = FakeAppMigrationRunner(),
    )
    private val removePreferencesLambda = lambdaRecorder<SessionId, Unit> { }
    private val switcher = DefaultSessionHomeserverSwitcher(
        sessionStore = sessionStore,
        matrixSessionCache = matrixSessionCache,
        activeRoomsHolder = FakeActiveRoomsHolder(),
        imageLoaderHolder = FakeImageLoaderHolder(),
        sessionPreferencesStoreFactory = FakeSessionPreferencesStoreFactory(removeLambda = removePreferencesLambda),
    )

    @Test
    fun `the previous client is closed before the next one is created, and the session stays signed in`() = runTest {
        val previousClient = matrixSessionCache.getOrRestore(A_SESSION_ID).getOrThrow()
        events.clear()
        switcher.displayedSessionSwitched.test {
            switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)
            assertThat(awaitItem()).isEqualTo(A_SESSION_ID)
        }
        assertThat(events).containsExactly("stop sync", "destroy", "restore with $NEW_URL").inOrder()
        assertThat(previousClient.sessionCoroutineScope.isActive).isFalse()
        val client = matrixSessionCache.getOrNull(A_SESSION_ID)
        assertThat(client).isNotNull()
        assertThat(client).isNotSameInstanceAs(previousClient)
        assertThat(matrixSessionCache.matrixClients.value).containsExactly(client)
        removePreferencesLambda.assertions().isCalledOnce()
        val session = sessionStore.getSession(A_SESSION_ID.value)
        assertThat(session).isEqualTo(
            aSessionData(sessionId = A_SESSION_ID.value, homeserverUrl = NEW_URL, accessToken = "token", isTokenValid = true)
        )
        assertThat(sessionStore.getSession(A_SESSION_ID_2.value)?.homeserverUrl).isEqualTo(OLD_URL)
    }

    @Test
    fun `the screens are closed before the client, so that they can still save what is being written`() = runTest {
        matrixSessionCache.getOrRestore(A_SESSION_ID)
        events.clear()
        backgroundScope.launch {
            switcher.screensToClose.collect {
                events.add("close the screens of ${it.sessionId}")
                delay(300)
                events.add("screens closed")
                it.onClosed()
            }
        }
        runCurrent()
        switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)
        assertThat(events).containsExactly(
            "close the screens of $A_SESSION_ID",
            "screens closed",
            "stop sync",
            "destroy",
            "restore with $NEW_URL",
        ).inOrder()
        // They also need a moment to save it
        assertThat(currentTime).isEqualTo(300 + 500)
    }

    @Test
    fun `screens which do not close do not prevent the switch`() = runTest {
        backgroundScope.launch { switcher.screensToClose.collect { } }
        runCurrent()
        assertThat(switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)).isTrue()
        assertThat(currentTime).isEqualTo(3_000)
    }

    @Test
    fun `there is nothing to wait for without screens, or for another account`() = runTest {
        switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)
        backgroundScope.launch { switcher.screensToClose.collect { events.add("close") } }
        runCurrent()
        switcher.switchHomeserverUrl(A_SESSION_ID_2, NEW_URL)
        assertThat(currentTime).isEqualTo(0)
        assertThat(events).doesNotContain("close")
    }

    @Test
    fun `the screens come back when the user signs out while they are closed`() = runTest {
        var isShuttingDown = false
        restoreResult = { Result.success(aClient(it) { isShuttingDown }) }
        matrixSessionCache.getOrRestore(A_SESSION_ID)
        backgroundScope.launch {
            switcher.screensToClose.collect {
                isShuttingDown = true
                it.onClosed()
            }
        }
        runCurrent()
        switcher.displayedSessionSwitched.test {
            assertThat(switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)).isFalse()
            assertThat(awaitItem()).isEqualTo(A_SESSION_ID)
        }
        assertThat(sessionStore.getSession(A_SESSION_ID.value)?.homeserverUrl).isEqualTo(OLD_URL)
    }

    @Test
    fun `a session which is being signed out is left alone`() = runTest {
        restoreResult = { Result.success(aClient(it) { true }) }
        val client = matrixSessionCache.getOrRestore(A_SESSION_ID).getOrThrow()
        events.clear()
        switcher.displayedSessionSwitched.test {
            assertThat(switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)).isFalse()
            expectNoEvents()
        }
        assertThat(events).isEmpty()
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isSameInstanceAs(client)
        assertThat(sessionStore.getSession(A_SESSION_ID.value)?.homeserverUrl).isEqualTo(OLD_URL)
    }

    @Test
    fun `it works when the app was closed`() = runTest {
        assertThat(switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)).isTrue()
        assertThat(events).containsExactly("restore with $NEW_URL")
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNotNull()
    }

    @Test
    fun `the screens of another account are not touched`() = runTest {
        switcher.displayedSessionSwitched.test {
            switcher.switchHomeserverUrl(A_SESSION_ID_2, NEW_URL)
            expectNoEvents()
        }
        assertThat(sessionStore.getSession(A_SESSION_ID_2.value)?.homeserverUrl).isEqualTo(NEW_URL)
    }

    @Test
    fun `nobody can get a client with the previous url during the switch`() = runTest {
        matrixSessionCache.getOrRestore(A_SESSION_ID)
        events.clear()
        val switch = async { switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL) }
        val clients = List(3) { async { matrixSessionCache.getOrRestore(A_SESSION_ID).getOrThrow() } }
        runCurrent()
        switch.await()
        assertThat(clients.map { it.await() }.toSet()).containsExactly(matrixSessionCache.getOrNull(A_SESSION_ID))
        assertThat(events.count { it.startsWith("restore") }).isEqualTo(1)
    }

    @Test
    fun `the new url is kept when the client can not be created`() = runTest {
        restoreResult = { Result.failure(AN_EXCEPTION) }
        switcher.displayedSessionSwitched.test {
            switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)
            // The screens have to react
            assertThat(awaitItem()).isEqualTo(A_SESSION_ID)
        }
        assertThat(sessionStore.getSession(A_SESSION_ID.value)?.homeserverUrl).isEqualTo(NEW_URL)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()
    }

    @Test
    fun `a session which was just removed is not created again`() = runTest {
        sessionStore.removeSession(A_SESSION_ID.value)
        assertThat(switcher.switchHomeserverUrl(A_SESSION_ID, NEW_URL)).isFalse()
        assertThat(sessionStore.getSession(A_SESSION_ID.value)).isNull()
    }

    private fun aClient(sessionId: SessionId, isShuttingDown: () -> Boolean = { false }) = FakeMatrixClient(
        sessionId = sessionId,
        sessionCoroutineScope = CoroutineScope(Job()),
        userIdServerNameLambda = { "server" },
        syncService = FakeSyncService().apply {
            stopSyncLambda = {
                events.add("stop sync")
                Result.success(Unit)
            }
        },
        destroyLambda = { events.add("destroy") },
        isShuttingDownResult = isShuttingDown,
    )
}
