/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import android.Manifest
import android.app.Application
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class DefaultServerMovedNotifierTest : RobolectricTest() {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val notificationManager = NotificationManagerCompat.from(context)
    private val notifier = DefaultServerMovedNotifier(context, notificationManager)

    @Test
    fun `notifyServerMoved - shows one notification, even after several moves`() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.notifyServerMoved()
        notifier.notifyServerMoved()
        val notification = notificationManager.activeNotifications.single().notification
        assertThat(notification.extras.getString(NotificationCompat.EXTRA_TITLE)).isEqualTo("Chat server found at a new address")
        assertThat(notification.extras.getString(NotificationCompat.EXTRA_TEXT)).isEqualTo("You are connected again.")
    }

    @Test
    fun `notifyOtherServer - says what to do, until the server is found`() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.notifyOtherServer(A_SESSION_ID)
        notifier.notifyOtherServer(A_SESSION_ID)
        val notification = notificationManager.activeNotifications.single().notification
        assertThat(notification.extras.getString(NotificationCompat.EXTRA_TITLE)).isEqualTo("This is not the chat server you signed in to")
        assertThat(notification.extras.getCharSequence(NotificationCompat.EXTRA_BIG_TEXT).toString())
            .isEqualTo("If your chat server was set up again, sign out of this app and sign in again. Otherwise, check the Wi-Fi.")
        notifier.notifyServerMoved()
        // Only the one of this session is removed
        notifier.notifyOtherServer(A_SESSION_ID_2)
        notifier.dismissOtherServer(A_SESSION_ID)
        assertThat(notificationManager.activeNotifications.map { it.notification.extras.getString(NotificationCompat.EXTRA_TITLE) })
            .containsExactly("Chat server found at a new address", "This is not the chat server you signed in to")
    }

    @Test
    fun `notifyServerMoved - does nothing without the permission`() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.notifyServerMoved()
        assertThat(notificationManager.activeNotifications).isEmpty()
    }
}
