/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.server

import io.element.android.libraries.matrix.api.core.SessionId

/**
 * On a local network, another homeserver can be at the address of the homeserver of a session, for instance when the user is on another Wi-Fi.
 * It does not know the session, and this must not be taken for the end of the session.
 */
interface SessionServerChecker {
    /**
     * @return true if it is known who the homeserver of [sessionId] is, and whatever answers at its address can not prove to be this homeserver.
     */
    suspend fun isAnotherServer(sessionId: SessionId): Boolean
}
