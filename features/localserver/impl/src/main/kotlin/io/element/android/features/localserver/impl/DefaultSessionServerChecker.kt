/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.server.SessionServerChecker
import io.element.android.libraries.sessionstorage.api.SessionStore

@ContributesBinding(AppScope::class)
class DefaultSessionServerChecker(
    private val sessionStore: SessionStore,
    private val serverIdentityStore: ServerIdentityStore,
    private val serverIdentityProbe: ServerIdentityProbe,
) : SessionServerChecker {
    override suspend fun isAnotherServer(sessionId: SessionId): Boolean {
        val session = sessionStore.getSession(sessionId.value) ?: return false
        val address = ServerAddress.fromUrl(session.homeserverUrl) ?: return false
        val identity = serverIdentityStore.get(session) ?: return false
        return serverIdentityProbe.probe(address)?.identity != identity
    }
}
