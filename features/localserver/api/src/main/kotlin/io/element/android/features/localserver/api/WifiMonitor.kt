/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.api

import kotlinx.coroutines.flow.Flow

interface WifiMonitor {
    /**
     * Whether the device is on a Wi-Fi or wired network, with or without internet access.
     */
    fun isConnected(): Flow<Boolean>
}
