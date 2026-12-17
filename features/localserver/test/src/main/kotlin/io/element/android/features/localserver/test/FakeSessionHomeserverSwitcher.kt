/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.test

import io.element.android.features.localserver.api.SessionHomeserverSwitcher
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.tests.testutils.lambda.lambdaError

class FakeSessionHomeserverSwitcher(
    private val switchHomeserverUrlLambda: suspend (SessionId, String) -> Boolean = { _, _ -> lambdaError() },
) : SessionHomeserverSwitcher {
    override suspend fun switchHomeserverUrl(sessionId: SessionId, homeserverUrl: String) = switchHomeserverUrlLambda(sessionId, homeserverUrl)
}
