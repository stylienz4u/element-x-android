/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.test.server

import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.server.SessionServerChecker
import io.element.android.tests.testutils.simulateLongTask

class FakeSessionServerChecker(
    private val isAnotherServerResult: (SessionId) -> Boolean = { false },
) : SessionServerChecker {
    override suspend fun isAnotherServer(sessionId: SessionId): Boolean = simulateLongTask {
        isAnotherServerResult(sessionId)
    }
}
