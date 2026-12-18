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
import io.element.android.features.localserver.api.LocalServiceBrowser
import io.element.android.libraries.androidutils.network.LocalNetworkAddressClassifier
import io.element.android.libraries.androidutils.network.LocalNetworkClassification
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

interface LocalServerSearch {
    /**
     * Look for a server on the current network, and keep listening for it until [timeout].
     * @param identity the server to find.
     * @param port where it listened before.
     * @param timeout how long to look for it.
     * @return its address, or null if it was not found.
     */
    suspend fun find(identity: ServerIdentity, port: Int, timeout: Duration): ServerAddress?
}

/**
 * Asks the network which servers it has, then tries the addresses around this device once, since some networks do not let devices announce
 * anything. Both only give candidates. The identity decides.
 */
@ContributesBinding(AppScope::class)
class DefaultLocalServerSearch(
    private val localServiceBrowser: LocalServiceBrowser,
    private val localNetworkScanner: LocalNetworkScanner,
    private val localNetworkAddressClassifier: LocalNetworkAddressClassifier,
    private val serverIdentityProbe: ServerIdentityProbe,
) : LocalServerSearch {
    override suspend fun find(identity: ServerIdentity, port: Int, timeout: Duration): ServerAddress? = withTimeoutOrNull(timeout) {
        merge(announced(identity), scanned(identity, port)).firstOrNull()
    }

    private fun announced(identity: ServerIdentity): Flow<ServerAddress> = localServiceBrowser.browse(SERVICE_TYPE)
        .map { services ->
            services.mapNotNull { ServerAddress.of(it.host, it.port) }
                .filter { localNetworkAddressClassifier.classify(it.url) == LocalNetworkClassification.LocalIp }
                .toSet()
        }
        .distinctUntilChanged()
        .flatMapLatest { addresses ->
            flow {
                // A server which starts can be announced before it answers
                var attempts = 0
                while (addresses.isNotEmpty()) {
                    emitAll(addresses.asFlow().onlyServer(identity))
                    delay(if (++attempts < FAST_ATTEMPTS) RETRY_DELAY else SLOW_RETRY_DELAY)
                }
            }
        }

    private fun scanned(identity: ServerIdentity, port: Int): Flow<ServerAddress> = flow {
        delay(SCAN_DELAY)
        emitAll(localNetworkScanner.scan(port).onlyServer(identity))
    }

    private fun Flow<ServerAddress>.onlyServer(identity: ServerIdentity): Flow<ServerAddress> = flatMapMerge(MAX_CONCURRENT_PROBES) { address ->
        flow { if (serverIdentityProbe.probe(address)?.identity == identity) emit(address) }
    }

    private companion object {
        const val SERVICE_TYPE = "_matrix-client._tcp"
        const val MAX_CONCURRENT_PROBES = 8
        const val FAST_ATTEMPTS = 10
        val RETRY_DELAY = 3.seconds
        val SLOW_RETRY_DELAY = 30.seconds
        val SCAN_DELAY = 2.seconds
    }
}
