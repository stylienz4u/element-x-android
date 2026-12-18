/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.preferences.test.FakePreferenceDataStoreFactory
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultServerIdentityStoreTest : RobolectricTest() {
    private val sessionObserver = FakeSessionObserver()
    private val preferences = FakePreferenceDataStoreFactory().create("any")
    private val store = DefaultServerIdentityStore(
        preferenceDataStoreFactory = object : PreferenceDataStoreFactory {
            override fun create(name: String): DataStore<Preferences> = preferences
        },
        sessionObserver = sessionObserver,
    )
    private val alice = aSessionData(sessionId = "@alice:chat.internal", deviceId = "A")
    private val bob = aSessionData(sessionId = "@bob:chat.internal", deviceId = "B")

    @Test
    fun `each session has its server`() = runTest {
        assertThat(store.get(alice)).isNull()
        assertThat(store.getCertificate(alice)).isNull()
        store.set(alice, aProof("key 1", certificate = byteArrayOf(1, 2, 3)))
        store.set(bob, aProof("key 2", certificate = byteArrayOf(-1, 0, 127)))
        assertThat(store.get(alice)).isEqualTo(ServerIdentity("chat.internal", "key 1"))
        assertThat(store.get(bob)).isEqualTo(ServerIdentity("chat.internal", "key 2"))
        assertThat(store.getCertificate(alice)).isEqualTo(byteArrayOf(1, 2, 3))
        assertThat(store.getCertificate(bob)).isEqualTo(byteArrayOf(-1, 0, 127))
    }

    @Test
    fun `signing in again starts from scratch`() = runTest {
        store.set(alice, aProof("key 1"))
        assertThat(store.get(alice.copy(deviceId = "A2"))).isNull()
        assertThat(store.getCertificate(alice.copy(deviceId = "A2"))).isNull()
    }

    @Test
    fun `the server of a removed session is forgotten`() = runTest {
        store.set(alice, aProof("key 1"))
        store.set(bob, aProof("key 2"))
        sessionObserver.onSessionDeleted(alice.userId)
        assertThat(store.get(alice)).isNull()
        assertThat(store.getCertificate(alice)).isNull()
        assertThat(store.get(bob)).isNotNull()
        assertThat(store.getCertificate(bob)).isNotNull()
    }

    @Test
    fun `a server which was remembered without its certificate is not known`() = runTest {
        store.set(alice, aProof("key 1"))
        store.set(bob, aProof("key 2"))
        // As the version of the app from before the connection was encrypted has left it
        preferences.edit { prefs ->
            val certificateOfAlice = prefs.asMap().keys.single { it.name.endsWith("_A_certificate") }
            prefs.remove(certificateOfAlice)
        }
        assertThat(store.get(alice)).isNull()
        assertThat(store.getCertificate(alice)).isNull()
        assertThat(store.get(bob)).isEqualTo(ServerIdentity("chat.internal", "key 2"))
    }

    private fun aProof(publicKey: String, certificate: ByteArray = aRootCertificate): ServerProof {
        return ServerProof(ServerIdentity("chat.internal", publicKey), certificate)
    }
}
