/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.libraries.permissions.api.localnetwork.LocalNetworkPermissionDialog
import kotlinx.collections.immutable.toImmutableList

open class LocalServersStatePreviewParam : PreviewParameterProvider<LocalServersState> {
    override val values: Sequence<LocalServersState>
        get() = sequenceOf(
            aLocalServersState(content = LocalServersContent.SearchOnDemand),
            aLocalServersState(content = LocalServersContent.NotOnWifi),
            aLocalServersState(content = LocalServersContent.Searching),
            aLocalServersState(content = LocalServersContent.NothingFound),
            aLocalServersState(
                content = aLocalServersContentFound(
                    aLocalServer(name = "Office", health = LocalServerHealth.Reachable(12)),
                    aLocalServer(name = "Workshop", address = "192.168.1.21:8008", health = LocalServerHealth.Checking),
                    aLocalServer(
                        name = "A server with a very long name which does not fit on one line",
                        address = "192.168.1.22:8008",
                        health = LocalServerHealth.Unreachable,
                    ),
                )
            ),
        )
}

internal fun aLocalServersState(
    content: LocalServersContent = LocalServersContent.Hidden,
    localNetworkPermissionDialog: LocalNetworkPermissionDialog = LocalNetworkPermissionDialog.None,
    eventSink: (LocalServersEvent) -> Unit = {},
) = LocalServersState(
    content = content,
    localNetworkPermissionDialog = localNetworkPermissionDialog,
    eventSink = eventSink,
)

internal fun aLocalServersContentFound(
    vararg servers: LocalServer = arrayOf(aLocalServer()),
) = LocalServersContent.Found(servers.toList().toImmutableList())

internal fun aLocalServer(
    name: String = "Office",
    address: String = "192.168.1.20:8008",
    health: LocalServerHealth = LocalServerHealth.Reachable(12),
) = LocalServer(
    name = name,
    address = address,
    url = "http://$address",
    health = health,
)
