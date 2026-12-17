/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.login.impl.localserver

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.localserver.api.LocalService
import io.element.android.features.localserver.api.LocalServiceBrowser
import io.element.android.features.localserver.api.WifiMonitor
import io.element.android.libraries.androidutils.network.LocalNetworkAddressClassifier
import io.element.android.libraries.androidutils.network.LocalNetworkClassification
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.seconds

sealed interface LocalServerSearch {
    data object NotOnWifi : LocalServerSearch
    data class Results(val servers: List<LocalServer>) : LocalServerSearch
}

interface LocalServerFinder {
    /**
     * Look for homeservers announced on the current Wi-Fi, and keep checking that they answer, until the flow is cancelled.
     */
    fun search(): Flow<LocalServerSearch>
}

@ContributesBinding(AppScope::class)
class DefaultLocalServerFinder(
    private val wifiMonitor: WifiMonitor,
    private val localServiceBrowser: LocalServiceBrowser,
    private val matrixServerProbe: MatrixServerProbe,
    private val localNetworkAddressClassifier: LocalNetworkAddressClassifier,
) : LocalServerFinder {
    override fun search(): Flow<LocalServerSearch> = wifiMonitor.isConnected()
        .flatMapLatest { isConnected ->
            if (isConnected) servers().map { LocalServerSearch.Results(it) } else flowOf(LocalServerSearch.NotOnWifi)
        }

    private fun servers(): Flow<List<LocalServer>> = localServiceBrowser.browse(SERVICE_TYPE)
        .map { services ->
            services
                .filter { it.isOnLocalNetwork() }
                .distinctBy { it.url() }
                .sortedBy { it.name }
        }
        .distinctUntilChanged()
        .flatMapLatest { services ->
            if (services.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(services.map { it.toServer() }) { it.toList() }
            }
        }

    private fun LocalService.toServer(): Flow<LocalServer> = flow {
        val server = LocalServer(
            name = displayName(),
            address = "$host:$port",
            url = url(),
            health = LocalServerHealth.Checking,
        )
        emit(server)
        while (true) {
            val responseTime = matrixServerProbe.probe(host, port)
            val health = responseTime?.let { LocalServerHealth.Reachable(it.inWholeMilliseconds) } ?: LocalServerHealth.Unreachable
            emit(server.copy(health = health))
            delay(PROBE_INTERVAL)
        }
    }

    /**
     * A service can be announced with any address. Do not let it send the user, and their password, out of the local network.
     */
    private suspend fun LocalService.isOnLocalNetwork(): Boolean {
        return port in 1..MAX_PORT && localNetworkAddressClassifier.classify(url()) == LocalNetworkClassification.LocalIp
    }

    private fun LocalService.url() = "http://$host:$port"

    // Remove the characters which could hide or reorder a part of what is displayed
    private fun LocalService.displayName() = name.replace(invisibleCharactersRegex, "").trim().ifEmpty { host }

    private companion object {
        const val SERVICE_TYPE = "_matrix-client._tcp"
        const val MAX_PORT = 65_535
        val PROBE_INTERVAL = 5.seconds
        val invisibleCharactersRegex = Regex("""\p{C}""")
    }
}
