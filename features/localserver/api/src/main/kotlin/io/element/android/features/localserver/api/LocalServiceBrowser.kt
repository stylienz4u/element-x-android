/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.api

import kotlinx.coroutines.flow.Flow

/**
 * A service announced on the local network. All of it is chosen by the announcer, so none of it can be trusted.
 */
data class LocalService(
    val name: String,
    val host: String,
    val port: Int,
)

interface LocalServiceBrowser {
    /**
     * The services of type [serviceType] (for instance `_http._tcp`) which are currently announced, using DNS-SD.
     * Browsing uses the network until the flow is cancelled.
     */
    fun browse(serviceType: String): Flow<List<LocalService>>
}
