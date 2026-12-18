/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.localserver.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.features.localserver.test.FakeSessionHomeserverSwitcher
import io.element.android.features.localserver.test.FakeWifiMonitor
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.permissions.test.FakeLocalNetworkPermissionAdvisor
import io.element.android.libraries.sessionstorage.api.SessionData
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

private val aUserId = SessionId("@alice:chat.internal")
private val aServer = ServerIdentity("chat.internal", "its key")
private val anotherServer = ServerIdentity("chat.internal", "another key")
private val oldAddress = ServerAddress("192.168.1.5", 8008)
private val newAddress = ServerAddress("192.168.1.9", 8008)

class DefaultLocalServerFollowerTest {
    private val probe = FakeServerIdentityProbe()
    private val identityStore = InMemoryServerIdentityStore()
    private val search = FakeLocalServerSearch { _, _ -> null }
    private val notifier = FakeServerMovedNotifier()
    private val wifiMonitor = FakeWifiMonitor()
    private val switches = mutableListOf<Pair<SessionId, String>>()

    @Test
    fun `followOnce - does not search without Wi-Fi`() = runTest {
        wifiMonitor.isConnected.value = false
        identityStore.identities[aUserId.value] = aServer
        createFollower().followOnce(aUserId)
        assertThat(probe.probed).containsExactly(oldAddress)
        assertThat(search.durations).isEmpty()
    }

    @Test
    fun `followOnce - a session which is signed out during the search is left alone`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        val sessionStore = InMemorySessionStore(listOf(aSession()))
        search.result = { _, _ ->
            sessionStore.updateData(aSession().copy(isTokenValid = false))
            newAddress
        }
        createFollower(sessionStore = sessionStore).followOnce(aUserId)
        assertThat(switches).isEmpty()
        assertThat(notifier.count).isEqualTo(0)
    }

    @Test
    fun `followOnce - says nothing when the switch was refused`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        search.result = { _, _ -> newAddress }
        createFollower(canSwitch = false).followOnce(aUserId)
        assertThat(notifier.count).isEqualTo(0)
    }

    @Test
    fun `followOnce - a server which did not prove who it is when the user signed in is never followed, and never asked`() = runTest {
        // For instance a session from before, without encryption, or the address of somebody else on another Wi-Fi
        probe.identities[oldAddress] = aServer
        listOf("http://192.168.1.5:8008/", "https://192.168.1.5:8008/").forEach { url ->
            createFollower(aSession(homeserverUrl = url)).followOnce(aUserId)
        }
        assertThat(probe.probed).isEmpty()
        assertThat(identityStore.identities).isEmpty()
        assertThat(search.durations).isEmpty()
        assertThat(switches).isEmpty()
    }

    @Test
    fun `followAll - a server which did not prove who it is when the user signed in is never asked`() = runTest {
        probe.identities[oldAddress] = aServer
        val job = launch { createFollower().followAll() }
        advanceTimeBy(24 * 3_600_000L)
        assertThat(probe.probed).isEmpty()
        assertThat(identityStore.identities).isEmpty()
        job.cancel()
    }

    @Test
    fun `followOnce - the server has not moved`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        probe.identities[oldAddress] = aServer
        createFollower().followOnce(aUserId)
        assertThat(probe.probed).containsExactly(oldAddress)
        assertThat(search.durations).isEmpty()
        assertThat(switches).isEmpty()
    }

    @Test
    fun `followOnce - the server has moved`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        search.result = { identity, port -> newAddress.takeIf { identity == aServer && port == 8008 } }
        createFollower().followOnce(aUserId)
        assertThat(switches).containsExactly(aUserId to "https://192.168.1.9:8008/")
        assertThat(notifier.count).isEqualTo(1)
    }

    @Test
    fun `followOnce - another server has taken the address`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        probe.identities[oldAddress] = anotherServer
        search.result = { _, _ -> newAddress }
        createFollower().followOnce(aUserId)
        assertThat(switches).containsExactly(aUserId to "https://192.168.1.9:8008/")
        // The known server is never replaced
        assertThat(identityStore.identities).containsExactly(aUserId.value, aServer)
    }

    @Test
    fun `followOnce - the server only restarts`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        val follower = createFollower()
        val job = launch { follower.followOnce(aUserId) }
        advanceTimeBy(500)
        probe.identities[oldAddress] = aServer
        job.join()
        assertThat(search.durations).isEmpty()
    }

    @Test
    fun `followOnce - the server comes back at the same address during the search`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        search.result = { _, _ -> oldAddress }
        createFollower().followOnce(aUserId)
        assertThat(switches).isEmpty()
        assertThat(notifier.count).isEqualTo(0)
    }

    @Test
    fun `followOnce - nothing happens for the other sessions`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        listOf(
            aSession(homeserverUrl = "https://matrix.org"),
            aSession(homeserverUrl = "http://8.8.8.8:8008"),
            aSession(homeserverUrl = "http://chat.local:8008"),
            aSession().copy(isTokenValid = false),
        ).forEach { createFollower(it).followOnce(aUserId) }
        createFollower().followOnce(SessionId("@unknown:chat.internal"))
        createFollower(shouldRequestPermission = true).followOnce(aUserId)
        assertThat(probe.probed).isEmpty()
        assertThat(search.durations).isEmpty()
    }

    @Test
    fun `followOnce - the app and a notification do not switch twice`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        search.result = { _, _ ->
            delay(3_000)
            newAddress
        }
        val follower = createFollower(switchDuration = 500)
        repeat(3) { launch { follower.followOnce(aUserId) } }
        advanceUntilIdle()
        assertThat(switches).hasSize(1)
        assertThat(notifier.count).isEqualTo(1)
    }

    @Test
    fun `followOnce - a switch which has started is always finished`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        search.result = { _, _ -> newAddress }
        val job = launch { createFollower(switchDuration = 2_000).followOnce(aUserId) }
        advanceTimeBy(1_500)
        assertThat(switches).isEmpty()
        job.cancel()
        advanceUntilIdle()
        assertThat(switches).hasSize(1)
    }

    @Test
    fun `followAll - checks regularly, and searches less and less when the server can not be found`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        probe.identities[oldAddress] = aServer
        val job = launch { createFollower().followAll() }
        runCurrent()
        assertThat(probe.probed).hasSize(1)
        advanceTimeBy(10_001)
        assertThat(probe.probed).hasSize(2)
        // Now the server is off
        probe.identities.clear()
        advanceTimeBy(15 * 60_000)
        assertThat(search.durations.map { it.inWholeSeconds }).containsExactly(8L, 16L, 32L, 64L, 128L, 256L, 256L, 256L).inOrder()
        assertThat(notifier.otherServerCount).isEqualTo(0)
        // And on again
        probe.identities[oldAddress] = aServer
        advanceTimeBy(5 * 60_000)
        probe.identities.clear()
        search.durations.clear()
        advanceTimeBy(15_000)
        assertThat(search.durations.first().inWholeSeconds).isEqualTo(8L)
        job.cancel()
    }

    @Test
    fun `followAll - tells once when another server stays at the address, until the known one is found`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        probe.identities[oldAddress] = anotherServer
        val job = launch { createFollower().followAll() }
        // The known one can need a moment to be found
        advanceTimeBy(50_000)
        assertThat(notifier.otherServerCount).isEqualTo(0)
        advanceTimeBy(30 * 60_000)
        assertThat(notifier.otherServerCount).isEqualTo(1)
        assertThat(notifier.otherServerShown).containsExactly(aUserId)
        assertThat(identityStore.identities).containsExactly(aUserId.value, aServer)
        assertThat(switches).isEmpty()
        search.result = { _, _ -> newAddress }
        advanceTimeBy(5 * 60_000)
        assertThat(switches).hasSize(1)
        assertThat(notifier.otherServerShown).isEmpty()
        job.cancel()
    }

    @Test
    fun `followAll - tells again when the other server comes back`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        probe.identities[oldAddress] = anotherServer
        val job = launch { createFollower().followAll() }
        advanceTimeBy(30 * 60_000)
        probe.identities[oldAddress] = aServer
        advanceTimeBy(5 * 60_000)
        assertThat(notifier.otherServerShown).isEmpty()
        probe.identities[oldAddress] = anotherServer
        advanceTimeBy(30 * 60_000)
        assertThat(notifier.otherServerCount).isEqualTo(2)
        assertThat(notifier.otherServerShown).containsExactly(aUserId)
        job.cancel()
    }

    @Test
    fun `followAll - the other server does not matter any more on another Wi-Fi or after signing out`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        probe.identities[oldAddress] = anotherServer
        val sessionStore = InMemorySessionStore(initialList = listOf(aSession()))
        // From before the app was closed
        notifier.notifyOtherServer(aUserId)
        val job = launch { createFollower(sessionStore = sessionStore).followAll() }
        runCurrent()
        assertThat(notifier.otherServerShown).isEmpty()
        advanceTimeBy(30 * 60_000)
        assertThat(notifier.otherServerShown).containsExactly(aUserId)
        wifiMonitor.isConnected.value = false
        runCurrent()
        assertThat(notifier.otherServerShown).isEmpty()
        wifiMonitor.isConnected.value = true
        advanceTimeBy(30 * 60_000)
        assertThat(notifier.otherServerShown).containsExactly(aUserId)
        sessionStore.removeSession(aUserId.value)
        runCurrent()
        assertThat(notifier.otherServerShown).isEmpty()
        job.cancel()
    }

    @Test
    fun `followAll - does not tell about the server of somebody else`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        probe.identities[oldAddress] = anotherServer.copy(serverName = "other.internal")
        val job = launch { createFollower().followAll() }
        advanceTimeBy(30 * 60_000)
        assertThat(notifier.otherServerCount).isEqualTo(0)
        job.cancel()
    }

    @Test
    fun `followAll - only on Wi-Fi, and checks at once when it comes back`() = runTest {
        wifiMonitor.isConnected.value = false
        identityStore.identities[aUserId.value] = aServer
        search.result = { _, _ -> newAddress }
        val job = launch { createFollower().followAll() }
        advanceTimeBy(60_000)
        assertThat(probe.probed).isEmpty()
        wifiMonitor.isConnected.value = true
        advanceTimeBy(1_001)
        assertThat(switches).hasSize(1)
        job.cancel()
    }

    @Test
    fun `followAll - a switch does not start the checks again`() = runTest {
        identityStore.identities[aUserId.value] = aServer
        search.result = { _, _ ->
            probe.identities[newAddress] = aServer
            newAddress
        }
        val job = launch { createFollower().followAll() }
        advanceTimeBy(1_001)
        assertThat(switches).hasSize(1)
        assertThat(probe.probed).doesNotContain(newAddress)
        advanceTimeBy(10_000)
        assertThat(probe.probed.last()).isEqualTo(newAddress)
        job.cancel()
    }

    private fun aSession(homeserverUrl: String = oldAddress.url) = aSessionData(
        sessionId = aUserId.value,
        homeserverUrl = homeserverUrl,
        isTokenValid = true,
    )

    private fun createFollower(
        session: SessionData = aSession(),
        shouldRequestPermission: Boolean = false,
        switchDuration: Long = 0,
        canSwitch: Boolean = true,
        sessionStore: SessionStore = InMemorySessionStore(listOf(session)),
    ): DefaultLocalServerFollower {
        return DefaultLocalServerFollower(
            sessionStore = sessionStore,
            wifiMonitor = wifiMonitor,
            serverIdentityProbe = probe,
            serverIdentityStore = identityStore,
            localServerSearch = search,
            sessionHomeserverSwitcher = FakeSessionHomeserverSwitcher { sessionId, url ->
                delay(switchDuration)
                switches.add(sessionId to url)
                sessionStore.getSession(sessionId.value)?.let { sessionStore.updateData(it.copy(homeserverUrl = url)) }
                canSwitch
            },
            serverMovedNotifier = notifier,
            localNetworkAddressClassifier = aClassifier,
            localNetworkPermissionAdvisor = FakeLocalNetworkPermissionAdvisor(shouldPrompt = shouldRequestPermission),
        )
    }
}
