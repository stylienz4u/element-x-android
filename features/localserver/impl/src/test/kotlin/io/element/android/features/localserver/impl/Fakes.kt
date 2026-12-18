/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import io.element.android.libraries.androidutils.network.DefaultLocalNetworkAddressClassifier
import io.element.android.libraries.androidutils.network.DnsResolver
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.api.SessionData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.onStart
import java.net.InetAddress
import kotlin.time.Duration

internal val realDispatchers = CoroutineDispatchers(io = Dispatchers.IO, computation = Dispatchers.Default, main = Dispatchers.Default)

// Only used with addresses, there is no name to resolve
internal val aClassifier = DefaultLocalNetworkAddressClassifier(object : DnsResolver {
    override suspend fun resolve(host: String): List<InetAddress> = listOf(InetAddress.getByName(host))
})

internal val aRootCertificate = byteArrayOf(1, 2, 3)

internal class FakeServerIdentityProbe(
    val identities: MutableMap<ServerAddress, ServerIdentity> = mutableMapOf(),
) : ServerIdentityProbe {
    val probed = mutableListOf<ServerAddress>()

    override suspend fun probe(address: ServerAddress): ServerProof? {
        probed.add(address)
        return identities[address]?.let { ServerProof(it, aRootCertificate) }
    }
}

internal class InMemoryServerIdentityStore(
    val identities: MutableMap<String, ServerIdentity> = mutableMapOf(),
) : ServerIdentityStore {
    val certificates = mutableMapOf<String, ByteArray>()

    override suspend fun get(session: SessionData): ServerIdentity? = identities[session.userId]

    override suspend fun getCertificate(session: SessionData): ByteArray? = certificates[session.userId]

    override suspend fun set(session: SessionData, proof: ServerProof) {
        identities[session.userId] = proof.identity
        certificates[session.userId] = proof.certificate
    }
}

internal class FakeLocalServerSearch(
    var result: suspend (ServerIdentity, Int) -> ServerAddress?,
) : LocalServerSearch {
    val durations = mutableListOf<Duration>()

    override suspend fun find(identity: ServerIdentity, port: Int, timeout: Duration): ServerAddress? {
        durations.add(timeout)
        return result(identity, port) ?: run {
            delay(timeout)
            null
        }
    }
}

internal class FakeLocalNetworkScanner(
    private val addresses: List<ServerAddress> = emptyList(),
) : LocalNetworkScanner {
    val scannedPorts = mutableListOf<Int>()

    override fun scan(port: Int): Flow<ServerAddress> = addresses.asFlow().onStart { scannedPorts.add(port) }
}

internal class FakeServerMovedNotifier : ServerMovedNotifier {
    var count = 0
        private set

    var otherServerCount = 0
        private set

    override fun notifyServerMoved() {
        count++
    }

    val otherServerShown = mutableSetOf<SessionId>()

    override fun notifyOtherServer(sessionId: SessionId) {
        otherServerCount++
        otherServerShown.add(sessionId)
    }

    override fun dismissOtherServer(sessionId: SessionId) {
        otherServerShown.remove(sessionId)
    }
}
