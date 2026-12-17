/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Duration

class FakeWifiMonitor(
    val isConnected: MutableStateFlow<Boolean> = MutableStateFlow(true),
) : WifiMonitor {
    override fun isConnected(): Flow<Boolean> = isConnected
}

class FakeLocalServiceBrowser(
    val services: MutableStateFlow<List<LocalService>> = MutableStateFlow(emptyList()),
) : LocalServiceBrowser {
    val browsedTypes = mutableListOf<String>()

    override fun browse(serviceType: String): Flow<List<LocalService>> {
        browsedTypes.add(serviceType)
        return services
    }
}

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
