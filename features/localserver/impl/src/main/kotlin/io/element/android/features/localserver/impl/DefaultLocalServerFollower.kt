/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.localserver.impl

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.localserver.api.LocalServerFollower
import io.element.android.features.localserver.api.SessionHomeserverSwitcher
import io.element.android.features.localserver.api.WifiMonitor
import io.element.android.libraries.androidutils.network.LocalNetworkAddressClassifier
import io.element.android.libraries.androidutils.network.LocalNetworkClassification
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.permissions.api.localnetwork.LocalNetworkPermissionAdvisor
import io.element.android.libraries.sessionstorage.api.SessionData
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.libraries.sessionstorage.api.toUserListFlow
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultLocalServerFollower(
    private val sessionStore: SessionStore,
    private val wifiMonitor: WifiMonitor,
    private val serverIdentityProbe: ServerIdentityProbe,
    private val serverIdentityStore: ServerIdentityStore,
    private val localServerSearch: LocalServerSearch,
    private val sessionHomeserverSwitcher: SessionHomeserverSwitcher,
    private val serverMovedNotifier: ServerMovedNotifier,
    private val localNetworkAddressClassifier: LocalNetworkAddressClassifier,
    private val localNetworkPermissionAdvisor: LocalNetworkPermissionAdvisor,
    private val systemClock: SystemClock,
) : LocalServerFollower {
    private enum class Result { Found, NotFound, OtherServer, Unknown }

    // The app and a notification can both find the server
    private val switchMutex = Mutex()

    override suspend fun followAll() {
        val userIds = sessionStore.sessionsFlow().toUserListFlow().map { it.toSet() }.distinctUntilChanged()
        combine(wifiMonitor.isConnected(), userIds) { isConnected, ids -> if (isConnected) ids else emptySet() }
            .distinctUntilChanged()
            .collectLatest { ids ->
                coroutineScope {
                    ids.forEach { launch { followForever(SessionId(it)) } }
                }
            }
    }

    override suspend fun followOnce(sessionId: SessionId) {
        follow(sessionId, FIRST_SEARCH_DURATION)
    }

    private suspend fun followForever(sessionId: SessionId) {
        var searchDuration = FIRST_SEARCH_DURATION
        var isOtherServerNotified = false
        // It can still be there from before the app was closed
        serverMovedNotifier.dismissOtherServer(sessionId)
        try {
            while (true) {
                val result = follow(sessionId, searchDuration)
                if (result == Result.Found && isOtherServerNotified) {
                    isOtherServerNotified = false
                    serverMovedNotifier.dismissOtherServer(sessionId)
                }
                when (result) {
                    Result.Found -> delay(CHECK_INTERVAL)
                    Result.Unknown -> delay(searchDuration)
                    // The search has waited already
                    Result.NotFound -> Unit
                    Result.OtherServer -> if (!isOtherServerNotified && searchDuration >= OTHER_SERVER_SEARCH_DURATION) {
                        isOtherServerNotified = true
                        serverMovedNotifier.notifyOtherServer(sessionId)
                    }
                }
                searchDuration = if (result == Result.Found) FIRST_SEARCH_DURATION else (searchDuration * 2).coerceAtMost(MAX_SEARCH_DURATION)
            }
        } finally {
            // Another Wi-Fi, or signed out
            serverMovedNotifier.dismissOtherServer(sessionId)
        }
    }

    private suspend fun follow(sessionId: SessionId, searchDuration: Duration): Result {
        val session = sessionStore.getSession(sessionId.value)?.takeIf { it.isTokenValid } ?: return Result.Found
        val address = session.localAddress() ?: return Result.Found
        val knownIdentity = serverIdentityStore.get(session) ?: return remember(sessionId, session, address)
        var identity = serverIdentityProbe.probe(address)?.identity
        if (identity != knownIdentity) {
            // Without it, no local server can be reached
            if (!wifiMonitor.isConnected().first()) return Result.NotFound
            // It may just be starting again
            delay(SECOND_CHECK_DELAY)
            identity = serverIdentityProbe.probe(address)?.identity
        }
        if (identity == knownIdentity) return Result.Found
        val newAddress = localServerSearch.find(knownIdentity, address.port, searchDuration)
            // All the local servers can have the same name, so this can be the known one after it was set up again, or somebody else's
            ?: return if (identity?.serverName == knownIdentity.serverName) Result.OtherServer else Result.NotFound
        if (newAddress != address) {
            // Never stop half way, the session would have no client
            withContext(NonCancellable) { switch(sessionId, from = session.homeserverUrl, to = newAddress) }
        }
        return Result.Found
    }

    private suspend fun switch(sessionId: SessionId, from: String, to: ServerAddress) = switchMutex.withLock {
        // Not if it was done in the meantime, or if the session has ended
        if (sessionStore.getSession(sessionId.value)?.takeIf { it.isTokenValid }?.homeserverUrl == from) {
            Timber.i("The server of $sessionId moved to $to")
            if (sessionHomeserverSwitcher.switchHomeserverUrl(sessionId, to.url)) {
                serverMovedNotifier.notifyServerMoved()
            }
        }
    }

    /**
     * The server met right after signing in is trusted, like the address typed by the user was. From then on, only this one is accepted.
     * Never later: most homeservers do not know this question, and on another Wi-Fi, somebody else can have their address and answer it.
     */
    private suspend fun remember(sessionId: SessionId, session: SessionData, address: ServerAddress): Result {
        val sessionAge = session.loginTimestamp?.let { systemClock.epochMillis() - it.time }
        if (sessionAge == null || sessionAge !in 0..MAX_AGE_TO_REMEMBER.inWholeMilliseconds) return Result.Found
        val proof = serverIdentityProbe.probe(address)?.takeIf { it.identity.serverName == sessionId.domainName } ?: return Result.Unknown
        serverIdentityStore.set(session, proof)
        Timber.i("The server of $sessionId can be followed")
        return Result.Found
    }

    private suspend fun SessionData.localAddress(): ServerAddress? {
        return ServerAddress.fromUrl(homeserverUrl)
            ?.takeIf { localNetworkAddressClassifier.classify(it.url) == LocalNetworkClassification.LocalIp }
            ?.takeIf { !localNetworkPermissionAdvisor.shouldRequestPermissionFor(it.url) }
    }

    private companion object {
        val CHECK_INTERVAL = 10.seconds
        val SECOND_CHECK_DELAY = 1.seconds
        val FIRST_SEARCH_DURATION = 8.seconds

        // Each search tries all the addresses around once, which is of no use most of the time on the Wi-Fi of somebody else
        val MAX_SEARCH_DURATION = 256.seconds

        // Not at once, the known server may need a moment after a change of the network
        val OTHER_SERVER_SEARCH_DURATION = 32.seconds
        val MAX_AGE_TO_REMEMBER = 5.minutes
    }
}
