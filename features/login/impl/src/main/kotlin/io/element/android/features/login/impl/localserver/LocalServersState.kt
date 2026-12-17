/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import androidx.compose.runtime.Immutable
import io.element.android.libraries.permissions.api.localnetwork.LocalNetworkPermissionDialog
import kotlinx.collections.immutable.ImmutableList

data class LocalServersState(
    val content: LocalServersContent,
    val localNetworkPermissionDialog: LocalNetworkPermissionDialog,
    val eventSink: (LocalServersEvent) -> Unit,
)

@Immutable
sealed interface LocalServersContent {
    data object Hidden : LocalServersContent

    // Android needs the user to allow access to the local network first
    data object SearchOnDemand : LocalServersContent
    data object NotOnWifi : LocalServersContent
    data object Searching : LocalServersContent
    data object NothingFound : LocalServersContent
    data class Found(val servers: ImmutableList<LocalServer>) : LocalServersContent
}
