/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.api

import io.element.android.libraries.matrix.api.core.SessionId

/**
 * Keeps the sessions connected when their homeserver, on the local network, gets another address.
 *
 * Only for homeservers which can prove who they are, see `ServerIdentityProbe`. Nothing happens for the other ones.
 */
interface LocalServerFollower {
    /**
     * Follow the homeservers of all the sessions until it is cancelled. It uses the network regularly, so only do it when the app is displayed.
     */
    suspend fun followAll()

    /**
     * Check once that the homeserver of [sessionId] is where it was, and look for it if it is not. Returns when the session can be used.
     */
    suspend fun followOnce(sessionId: SessionId)
}
