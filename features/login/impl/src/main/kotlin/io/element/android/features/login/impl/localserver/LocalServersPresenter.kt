/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.login.impl.localserver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import dev.zacsweers.metro.Inject
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.login.impl.localnetwork.LocalNetworkPermissionGate
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.permissions.api.localnetwork.LocalNetworkPermissionAdvisor
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transformLatest
import kotlin.time.Duration.Companion.seconds

/**
 * Offers the homeservers found on the current Wi-Fi. It never selects one by itself: anyone on the network can announce a server,
 * so the user has to choose.
 */
@Inject
class LocalServersPresenter(
    private val localServerFinder: LocalServerFinder,
    private val enterpriseService: EnterpriseService,
    private val localNetworkPermissionAdvisor: LocalNetworkPermissionAdvisor,
    private val localNetworkPermissionGate: LocalNetworkPermissionGate,
) : Presenter<LocalServersState> {
    @Composable
    override fun present(): LocalServersState {
        // Null when it is not known yet, or when the user is not free to choose a server
        var canSearch by remember { mutableStateOf<Boolean?>(null) }

        val gateState = localNetworkPermissionGate.present<Unit>(
            urlOf = { ANY_LOCAL_URL },
            onProceed = { canSearch = true },
        )

        LaunchedEffect(Unit) {
            if (enterpriseService.canConnectToAnyAccountProvider()) {
                canSearch = !localNetworkPermissionAdvisor.shouldRequestPermissionFor(ANY_LOCAL_URL)
            }
        }

        // Stop using the network when the app is in background
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val content by produceState<LocalServersContent>(LocalServersContent.Hidden, canSearch, lifecycle) {
            when (canSearch) {
                null -> value = LocalServersContent.Hidden
                false -> value = LocalServersContent.SearchOnDemand
                true -> localServerFinder.search().toContent().flowWithLifecycle(lifecycle).collect { value = it }
            }
        }

        fun handleEvent(event: LocalServersEvent) {
            when (event) {
                LocalServersEvent.Search -> gateState.submit(Unit)
                LocalServersEvent.RequestLocalNetworkPermission -> gateState.requestPermission()
                LocalServersEvent.DismissLocalNetworkPermission -> gateState.abort()
            }
        }

        return LocalServersState(
            content = content,
            localNetworkPermissionDialog = gateState.dialog,
            eventSink = ::handleEvent,
        )
    }

    private fun Flow<LocalServerSearch>.toContent(): Flow<LocalServersContent> = transformLatest { search ->
        when (search) {
            LocalServerSearch.NotOnWifi -> emit(LocalServersContent.NotOnWifi)
            is LocalServerSearch.Results -> {
                if (search.servers.isEmpty()) {
                    emit(LocalServersContent.Searching)
                    // The search goes on, a server can still be found later
                    delay(NOTHING_FOUND_DELAY)
                    emit(LocalServersContent.NothingFound)
                } else {
                    emit(LocalServersContent.Found(search.servers.toImmutableList()))
                }
            }
        }
    }

    private companion object {
        // Used to ask for the permission before any server is known. Names in .local are always on the local network.
        const val ANY_LOCAL_URL = "http://homeserver.local"
        val NOTHING_FOUND_DELAY = 8.seconds
    }
}
