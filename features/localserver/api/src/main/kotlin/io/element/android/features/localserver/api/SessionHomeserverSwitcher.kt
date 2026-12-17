/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.api

import io.element.android.libraries.matrix.api.core.SessionId

interface SessionHomeserverSwitcher {
    /**
     * Use [homeserverUrl] for an existing session, which stays signed in. The access token is sent to this url, so make sure that it is the
     * same homeserver.
     * @return false if the session is being signed out, or does not exist any more.
     */
    suspend fun switchHomeserverUrl(sessionId: SessionId, homeserverUrl: String): Boolean
}
