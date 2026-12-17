/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.sessionstorage.api.SessionData
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultSessionServerCheckerTest {
    private val address = ServerAddress("192.168.1.10", 8008)
    private val identity = ServerIdentity(serverName = "chat.internal", publicKey = "key")
    private val session = aSessionData(sessionId = A_SESSION_ID.value, homeserverUrl = address.url)

    @Test
    fun `the known server is not another one`() = runTest {
        assertThat(isAnotherServer(known = identity, answering = identity)).isFalse()
    }

    @Test
    fun `a server with another key is another one, even with the same name`() = runTest {
        assertThat(isAnotherServer(known = identity, answering = identity.copy(publicKey = "another"))).isTrue()
    }

    @Test
    fun `a server without a proof is another one`() = runTest {
        assertThat(isAnotherServer(known = identity, answering = null)).isTrue()
    }

    @Test
    fun `nothing is assumed when the server of the session has never been identified`() = runTest {
        assertThat(isAnotherServer(known = null, answering = null)).isFalse()
        assertThat(isAnotherServer(known = null, answering = identity)).isFalse()
    }

    @Test
    fun `nothing is assumed when the session does not exist or has no local address`() = runTest {
        assertThat(isAnotherServer(known = identity, answering = null, sessions = emptyList())).isFalse()
        val publicSession = aSessionData(sessionId = A_SESSION_ID.value, homeserverUrl = "https://example.org")
        assertThat(isAnotherServer(known = identity, answering = null, sessions = listOf(publicSession))).isFalse()
    }

    private suspend fun isAnotherServer(known: ServerIdentity?, answering: ServerIdentity?, sessions: List<SessionData> = listOf(session)): Boolean {
        val store = InMemoryServerIdentityStore()
        known?.let { store.identities[A_SESSION_ID.value] = it }
        return DefaultSessionServerChecker(
            sessionStore = InMemorySessionStore(initialList = sessions),
            serverIdentityStore = store,
            serverIdentityProbe = FakeServerIdentityProbe().apply { answering?.let { identities[address] = it } },
        ).isAnotherServer(A_SESSION_ID)
    }
}
