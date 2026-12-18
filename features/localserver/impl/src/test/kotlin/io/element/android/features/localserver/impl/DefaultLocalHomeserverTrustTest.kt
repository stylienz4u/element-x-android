/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.sessionstorage.test.aSessionData
import kotlinx.coroutines.test.runTest
import org.junit.Test

private val anAddress = ServerAddress("192.168.1.5", 8008)
private val aServer = ServerIdentity("chat.internal", "its key")

class DefaultLocalHomeserverTrustTest {
    private val probe = FakeServerIdentityProbe()
    private val identityStore = InMemoryServerIdentityStore()
    private val trust = DefaultLocalHomeserverTrust(probe, identityStore, aClassifier)

    @Test
    fun `discover - a server which proves who it is is reached encrypted, however its address was entered`() = runTest {
        probe.identities[anAddress] = aServer
        listOf("http://192.168.1.5:8008", "https://192.168.1.5:8008/", "192.168.1.5:8008").forEach { homeserver ->
            val trusted = trust.discover(homeserver)!!
            assertThat(trusted.url).isEqualTo("https://192.168.1.5:8008/")
            assertThat(trusted.serverName).isEqualTo("chat.internal")
            assertThat(trusted.publicKey).isEqualTo("its key")
            assertThat(trusted.rootCertificate).isEqualTo(aRootCertificate)
        }
    }

    @Test
    fun `discover - a server which can not prove who it is is reached like before`() = runTest {
        assertThat(trust.discover("http://192.168.1.5:8008")).isNull()
        assertThat(probe.probed).containsExactly(anAddress)
    }

    @Test
    fun `discover - servers on the internet and names are never asked`() = runTest {
        listOf("matrix.org", "https://matrix.org", "https://8.8.8.8:8008", "http://chat.local:8008", "chat.local:8008", "").forEach { homeserver ->
            assertThat(trust.discover(homeserver)).isNull()
        }
        assertThat(probe.probed).isEmpty()
    }

    @Test
    fun `the certificate of a session is the one of the server it was created with`() = runTest {
        probe.identities[anAddress] = aServer
        val alice = aSessionData(sessionId = "@alice:chat.internal")
        val bob = aSessionData(sessionId = "@bob:chat.internal")
        assertThat(trust.getRootCertificate(alice)).isNull()

        trust.remember(alice, trust.discover("http://192.168.1.5:8008")!!)

        assertThat(trust.getRootCertificate(alice)).isEqualTo(aRootCertificate)
        assertThat(identityStore.get(alice)).isEqualTo(aServer)
        // The other sessions are checked as usual
        assertThat(trust.getRootCertificate(bob)).isNull()
    }
}
