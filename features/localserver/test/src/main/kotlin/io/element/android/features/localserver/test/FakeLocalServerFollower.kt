/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.test

import io.element.android.features.localserver.api.LocalServerFollower
import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.awaitCancellation

class FakeLocalServerFollower(
    private val followAllLambda: () -> Unit = {},
    private val followOnceLambda: (SessionId) -> Unit = {},
) : LocalServerFollower {
    override suspend fun followAll() {
        followAllLambda()
        awaitCancellation()
    }

    override suspend fun followOnce(sessionId: SessionId) = followOnceLambda(sessionId)
}
