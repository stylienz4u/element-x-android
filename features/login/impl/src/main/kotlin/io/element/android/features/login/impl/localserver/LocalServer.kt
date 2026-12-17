/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import androidx.compose.runtime.Immutable

/**
 * A homeserver announced on the Wi-Fi the device is connected to.
 * @property name The name chosen by whoever announced it. Anyone on the network can announce any name, so always show [address] too.
 * @property address The host and port, for display.
 * @property url The homeserver url to sign in to.
 * @property health Whether the server answers.
 */
data class LocalServer(
    val name: String,
    val address: String,
    val url: String,
    val health: LocalServerHealth,
)

@Immutable
sealed interface LocalServerHealth {
    data object Checking : LocalServerHealth
    data class Reachable(val responseTimeMillis: Long) : LocalServerHealth
    data object Unreachable : LocalServerHealth
}
