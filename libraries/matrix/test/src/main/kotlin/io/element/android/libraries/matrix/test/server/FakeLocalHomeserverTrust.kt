/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.test.server

import io.element.android.libraries.matrix.api.server.LocalHomeserverTrust
import io.element.android.libraries.matrix.api.server.TrustedHomeserver
import io.element.android.libraries.sessionstorage.api.SessionData
import io.element.android.tests.testutils.simulateLongTask

class FakeLocalHomeserverTrust(
    private val discoverResult: (String) -> TrustedHomeserver? = { null },
    private val onRemember: (SessionData, TrustedHomeserver) -> Unit = { _, _ -> },
) : LocalHomeserverTrust {
    private val remembered = mutableMapOf<String, TrustedHomeserver>()

    override suspend fun discover(homeserver: String): TrustedHomeserver? = simulateLongTask {
        discoverResult(homeserver)
    }

    override suspend fun remember(sessionData: SessionData, homeserver: TrustedHomeserver) = simulateLongTask {
        onRemember(sessionData, homeserver)
        remembered[sessionData.userId] = homeserver
    }

    override suspend fun getRootCertificate(sessionData: SessionData): ByteArray? = remembered[sessionData.userId]?.rootCertificate
}
