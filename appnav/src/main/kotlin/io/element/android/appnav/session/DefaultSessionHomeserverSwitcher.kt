/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.appnav.session

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.element.android.features.localserver.api.SessionHomeserverSwitcher
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrixmedia.api.ImageLoaderHolder
import io.element.android.libraries.preferences.api.store.SessionPreferencesStoreFactory
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.services.appnavstate.api.ActiveRoomsHolder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import timber.log.Timber

/**
 * The url of a client can not be changed, so the client has to be replaced.
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<SessionHomeserverSwitcher>())
class DefaultSessionHomeserverSwitcher(
    private val sessionStore: SessionStore,
    private val matrixSessionCache: MatrixSessionCache,
    private val activeRoomsHolder: ActiveRoomsHolder,
    private val imageLoaderHolder: ImageLoaderHolder,
    private val sessionPreferencesStoreFactory: SessionPreferencesStoreFactory,
) : SessionHomeserverSwitcher {
    private val _displayedSessionSwitched = MutableSharedFlow<SessionId>()

    /**
     * Emits when the client of the displayed session was replaced, so that the screens which use the previous one are replaced too.
     */
    val displayedSessionSwitched: SharedFlow<SessionId> = _displayedSessionSwitched.asSharedFlow()

    override suspend fun switchHomeserverUrl(sessionId: SessionId, homeserverUrl: String): Boolean {
        val result = matrixSessionCache.replace(sessionId) {
            // The client is closed, so it can not write the previous url again
            activeRoomsHolder.clear(sessionId)
            imageLoaderHolder.remove(sessionId)
            sessionPreferencesStoreFactory.remove(sessionId)
            sessionStore.getSession(sessionId.value)?.let { sessionStore.updateData(it.copy(homeserverUrl = homeserverUrl)) }
        } ?: return false
        result.onFailure {
            Timber.e(it, "Unable to restore $sessionId with another homeserver url")
        }
        if (sessionStore.getLatestSession()?.userId == sessionId.value) {
            _displayedSessionSwitched.emit(sessionId)
        }
        return sessionStore.getSession(sessionId.value)?.homeserverUrl == homeserverUrl
    }
}
