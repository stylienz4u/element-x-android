/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.login.impl.R
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.ButtonSize
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.permissions.api.localnetwork.LocalNetworkPermissionDialogView

/**
 * The homeservers found on the current Wi-Fi, or what prevents finding one.
 */
@Composable
fun LocalServersView(
    state: LocalServersState,
    enabled: Boolean,
    onServerClick: (LocalServer) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        when (val content = state.content) {
            LocalServersContent.Hidden -> Unit
            LocalServersContent.SearchOnDemand -> TextButton(
                text = stringResource(R.string.screen_change_server_local_servers_action_search),
                onClick = { state.eventSink(LocalServersEvent.Search) },
                enabled = enabled,
                size = ButtonSize.Medium,
                leadingIcon = IconSource.Vector(CompoundIcons.Search()),
            )
            LocalServersContent.NotOnWifi -> InfoText(stringResource(R.string.screen_change_server_local_servers_not_on_wifi))
            LocalServersContent.Searching -> Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                InfoText(stringResource(R.string.screen_change_server_local_servers_searching))
            }
            LocalServersContent.NothingFound -> InfoText(stringResource(R.string.screen_change_server_local_servers_nothing_found))
            is LocalServersContent.Found -> {
                Text(
                    modifier = Modifier.semantics { heading() },
                    text = stringResource(R.string.screen_change_server_local_servers_title),
                    style = ElementTheme.typography.fontBodyLgMedium,
                    color = ElementTheme.colors.textPrimary,
                )
                InfoText(stringResource(R.string.screen_change_server_local_servers_warning))
                content.servers.forEach { server ->
                    // The list can change while a row is pressed. The press must not go to the server which takes its place.
                    key(server.url) {
                        LocalServerRow(
                            server = server,
                            enabled = enabled,
                            onClick = { onServerClick(server) },
                        )
                    }
                }
            }
        }
    }

    LocalNetworkPermissionDialogView(
        dialog = state.localNetworkPermissionDialog,
        onSubmit = { state.eventSink(LocalServersEvent.RequestLocalNetworkPermission) },
        onDismiss = { state.eventSink(LocalServersEvent.DismissLocalNetworkPermission) },
    )
}

@Composable
private fun LocalServerRow(
    server: LocalServer,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Host())),
        supportingContent = {
            Column {
                Text(text = server.address)
                Text(
                    text = server.health.text(),
                    color = when (server.health) {
                        LocalServerHealth.Checking -> ElementTheme.colors.textSecondary
                        is LocalServerHealth.Reachable -> ElementTheme.colors.textSuccessPrimary
                        LocalServerHealth.Unreachable -> ElementTheme.colors.textCriticalPrimary
                    },
                )
            }
        },
        enabled = enabled,
        onClick = onClick,
    ) {
        Text(
            text = server.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LocalServerHealth.text(): String = when (this) {
    LocalServerHealth.Checking -> stringResource(R.string.screen_change_server_local_servers_status_checking)
    is LocalServerHealth.Reachable -> stringResource(R.string.screen_change_server_local_servers_status_reachable, responseTimeMillis)
    LocalServerHealth.Unreachable -> stringResource(R.string.screen_change_server_local_servers_status_unreachable)
}

@Composable
private fun InfoText(text: String) {
    Text(
        text = text,
        style = ElementTheme.typography.fontBodyMdRegular,
        color = ElementTheme.colors.textSecondary,
    )
}

@PreviewsDayNight
@Composable
internal fun LocalServersViewPreview(@PreviewParameter(LocalServersStatePreviewParam::class) state: LocalServersState) = ElementPreview {
    LocalServersView(
        state = state,
        enabled = true,
        onServerClick = {},
    )
}
