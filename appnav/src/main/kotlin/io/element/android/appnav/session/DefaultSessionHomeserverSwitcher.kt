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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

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
    /**
     * The screens of a session, which have to be closed because its client is about to be replaced. They still can save what is being written.
     */
    class ScreensToClose(val sessionId: SessionId) {
        private val closed = CompletableDeferred<Unit>()

        fun onClosed() {
            closed.complete(Unit)
        }

        internal suspend fun awaitClosed() = closed.await()
    }

    private val _screensToClose = MutableSharedFlow<ScreensToClose>()
    val screensToClose: SharedFlow<ScreensToClose> = _screensToClose.asSharedFlow()

    private val _displayedSessionSwitched = MutableSharedFlow<SessionId>()

    /**
     * Emits when the client of the displayed session was replaced, so that the screens which use the previous one are replaced too.
     */
    val displayedSessionSwitched: SharedFlow<SessionId> = _displayedSessionSwitched.asSharedFlow()

    override suspend fun switchHomeserverUrl(sessionId: SessionId, homeserverUrl: String): Boolean {
        if (matrixSessionCache.getOrNull(sessionId)?.isShuttingDown == true) return false
        val isDisplayed = sessionStore.getLatestSession()?.userId == sessionId.value
        if (isDisplayed) closeScreens(sessionId)
        val result = matrixSessionCache.replace(sessionId) {
            // The client is closed, so it can not write the previous url again
            activeRoomsHolder.clear(sessionId)
            imageLoaderHolder.remove(sessionId)
            sessionPreferencesStoreFactory.remove(sessionId)
            sessionStore.getSession(sessionId.value)?.let { sessionStore.updateData(it.copy(homeserverUrl = homeserverUrl)) }
        }
        result?.onFailure {
            Timber.e(it, "Unable to restore $sessionId with another homeserver url")
        }
        // Even if nothing was done, the screens have to come back
        if (isDisplayed) _displayedSessionSwitched.emit(sessionId)
        return result != null && sessionStore.getSession(sessionId.value)?.homeserverUrl == homeserverUrl
    }

    private suspend fun closeScreens(sessionId: SessionId) {
        // The app can run without any screen, for instance to handle a push
        if (_screensToClose.subscriptionCount.value == 0) return
        val screens = ScreensToClose(sessionId)
        withTimeoutOrNull(CLOSE_TIMEOUT) {
            _screensToClose.emit(screens)
            screens.awaitClosed()
        }
        // When they close, they save the draft of a message. This is done by the client, and nothing tells when it has finished.
        delay(SAVE_DURATION)
    }

    private companion object {
        // They can not close while the app is in background
        val CLOSE_TIMEOUT = 2_500.milliseconds
        val SAVE_DURATION = 500.milliseconds
    }
}
