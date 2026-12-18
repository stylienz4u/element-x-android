/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.server

import io.element.android.libraries.sessionstorage.api.SessionData

/**
 * A homeserver on a local network can not get a certificate from an authority, so an encrypted connection to it can not be checked like the
 * other ones. Some of these homeservers can prove who they are with a key of their own, and give a certificate which only they can use.
 */
interface LocalHomeserverTrust {
    /**
     * Ask [homeserver], as it was entered by the user, who it is. Nothing about the user is sent.
     * @return null if it is not on the local network, or if it can not prove who it is. It is then reached like any other homeserver.
     */
    suspend fun discover(homeserver: String): TrustedHomeserver?

    /**
     * Keep who the homeserver of a new session is. To do before the client of this session is created, which needs it to reach the homeserver.
     */
    suspend fun remember(sessionData: SessionData, homeserver: TrustedHomeserver)

    /**
     * @return the only root certificate, DER encoded, to accept from the homeserver of this session, or null for the usual checks.
     */
    suspend fun getRootCertificate(sessionData: SessionData): ByteArray?
}

/**
 * @property url Where to reach it, always encrypted.
 * @property serverName The domain of its user ids.
 * @property publicKey The key it has proven to own, X.509 and base64 encoded.
 * @property rootCertificate The only root certificate, DER encoded, to accept from it. It only works for the owner of [publicKey].
 */
class TrustedHomeserver(
    val url: String,
    val serverName: String,
    val publicKey: String,
    val rootCertificate: ByteArray,
)
