/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.preferences.test.FakePreferenceDataStoreFactory
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultServerIdentityStoreTest : RobolectricTest() {
    private val sessionObserver = FakeSessionObserver()
    private val store = DefaultServerIdentityStore(FakePreferenceDataStoreFactory(), sessionObserver)
    private val alice = aSessionData(sessionId = "@alice:chat.internal", deviceId = "A")
    private val bob = aSessionData(sessionId = "@bob:chat.internal", deviceId = "B")

    @Test
    fun `each session has its server`() = runTest {
        assertThat(store.get(alice)).isNull()
        store.set(alice, ServerIdentity("chat.internal", "key 1"))
        store.set(bob, ServerIdentity("chat.internal", "key 2"))
        assertThat(store.get(alice)).isEqualTo(ServerIdentity("chat.internal", "key 1"))
        assertThat(store.get(bob)).isEqualTo(ServerIdentity("chat.internal", "key 2"))
    }

    @Test
    fun `signing in again starts from scratch`() = runTest {
        store.set(alice, ServerIdentity("chat.internal", "key 1"))
        assertThat(store.get(alice.copy(deviceId = "A2"))).isNull()
    }

    @Test
    fun `the server of a removed session is forgotten`() = runTest {
        store.set(alice, ServerIdentity("chat.internal", "key 1"))
        store.set(bob, ServerIdentity("chat.internal", "key 2"))
        sessionObserver.onSessionDeleted(alice.userId)
        assertThat(store.get(alice)).isNull()
        assertThat(store.get(bob)).isNotNull()
    }
}
