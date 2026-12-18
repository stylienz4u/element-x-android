/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.androidutils.network.LocalNetworkAddressClassifier
import io.element.android.libraries.androidutils.network.LocalNetworkClassification
import io.element.android.libraries.matrix.api.server.LocalHomeserverTrust
import io.element.android.libraries.matrix.api.server.TrustedHomeserver
import io.element.android.libraries.sessionstorage.api.SessionData
import timber.log.Timber

/**
 * The homeserver is trusted when the user signs in, like the address which the user entered is. From then on, the session only talks to the
 * owner of the key which was proven at that moment, at whatever address it is found, see [DefaultLocalServerFollower].
 */
@ContributesBinding(AppScope::class)
class DefaultLocalHomeserverTrust(
    private val serverIdentityProbe: ServerIdentityProbe,
    private val serverIdentityStore: ServerIdentityStore,
    private val localNetworkAddressClassifier: LocalNetworkAddressClassifier,
) : LocalHomeserverTrust {
    override suspend fun discover(homeserver: String): TrustedHomeserver? {
        // Never ask a server on the internet, or a name: only an address of the local network has no other way to be checked
        val address = ServerAddress.fromUserInput(homeserver)
            ?.takeIf { localNetworkAddressClassifier.classify(it.url) == LocalNetworkClassification.LocalIp }
            ?: return null
        val proof = serverIdentityProbe.probe(address) ?: return null
        Timber.i("The server at $address has a certificate of its own")
        return TrustedHomeserver(
            url = address.url,
            serverName = proof.identity.serverName,
            publicKey = proof.identity.publicKey,
            rootCertificate = proof.certificate,
        )
    }

    override suspend fun remember(sessionData: SessionData, homeserver: TrustedHomeserver) {
        serverIdentityStore.set(
            session = sessionData,
            proof = ServerProof(
                identity = ServerIdentity(serverName = homeserver.serverName, publicKey = homeserver.publicKey),
                certificate = homeserver.rootCertificate,
            ),
        )
    }

    override suspend fun getRootCertificate(sessionData: SessionData): ByteArray? = serverIdentityStore.getCertificate(sessionData)
}
