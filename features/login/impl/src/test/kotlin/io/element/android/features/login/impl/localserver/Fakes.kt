/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import kotlinx.coroutines.flow.Flow
import kotlin.time.Duration

class FakeMatrixServerProbe(
    var result: (host: String, port: Int) -> Duration?,
) : MatrixServerProbe {
    override suspend fun probe(host: String, port: Int): Duration? = result(host, port)
}

class FakeLocalServerFinder(
    private val search: Flow<LocalServerSearch>,
) : LocalServerFinder {
    var searchCount = 0
        private set

    override fun search(): Flow<LocalServerSearch> {
        searchCount++
        return search
    }
}
