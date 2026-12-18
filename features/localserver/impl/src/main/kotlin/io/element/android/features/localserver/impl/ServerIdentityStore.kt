/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.androidutils.hash.hash
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.sessionstorage.api.SessionData
import io.element.android.libraries.sessionstorage.api.observer.SessionListener
import io.element.android.libraries.sessionstorage.api.observer.SessionObserver
import kotlinx.coroutines.flow.first
import kotlin.io.encoding.Base64

/**
 * Remembers which server each session was created with. Signing in again starts from scratch, since it creates another device.
 */
interface ServerIdentityStore {
    /**
     * @return the server of [session], if its certificate is known too.
     */
    suspend fun get(session: SessionData): ServerIdentity?

    /**
     * @return the root certificate, DER encoded, to reach the server of [session] with.
     */
    suspend fun getCertificate(session: SessionData): ByteArray?
    suspend fun set(session: SessionData, proof: ServerProof)
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultServerIdentityStore(
    preferenceDataStoreFactory: PreferenceDataStoreFactory,
    sessionObserver: SessionObserver,
) : ServerIdentityStore {
    private val store = preferenceDataStoreFactory.create("elementx_local_server_identities")

    init {
        sessionObserver.addListener(object : SessionListener {
            override suspend fun onSessionDeleted(userId: String, wasLastSession: Boolean) {
                store.edit { prefs ->
                    prefs.asMap().keys
                        .filter { it.name.startsWith(prefix(userId)) }
                        .forEach { prefs.remove(it) }
                }
            }
        })
    }

    override suspend fun get(session: SessionData): ServerIdentity? {
        val prefs = store.data.first()
        // The app has remembered servers without a certificate before it encrypted the connection. Such a session must never follow its server
        // to https: with no certificate of its own to trust, any official one would do.
        prefs[session.key("certificate")] ?: return null
        return ServerIdentity(
            serverName = prefs[session.key("serverName")] ?: return null,
            publicKey = prefs[session.key("publicKey")] ?: return null,
        )
    }

    override suspend fun getCertificate(session: SessionData): ByteArray? {
        return store.data.first()[session.key("certificate")]?.let { Base64.decode(it) }
    }

    override suspend fun set(session: SessionData, proof: ServerProof) {
        store.edit { prefs ->
            prefs[session.key("serverName")] = proof.identity.serverName
            prefs[session.key("publicKey")] = proof.identity.publicKey
            prefs[session.key("certificate")] = Base64.encode(proof.certificate)
        }
    }

    private fun prefix(userId: String) = userId.hash().take(16) + "_"

    private fun SessionData.key(name: String): Preferences.Key<String> = stringPreferencesKey("${prefix(userId)}${deviceId}_$name")
}
