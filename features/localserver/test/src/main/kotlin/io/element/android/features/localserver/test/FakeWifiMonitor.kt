/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.test

import io.element.android.features.localserver.api.WifiMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeWifiMonitor(
    val isConnected: MutableStateFlow<Boolean> = MutableStateFlow(true),
) : WifiMonitor {
    override fun isConnected(): Flow<Boolean> = isConnected
}
