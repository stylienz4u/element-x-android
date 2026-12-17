/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.designsystem.utils.CommonDrawables
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.matrix.api.core.SessionId
import timber.log.Timber

interface ServerMovedNotifier {
    /**
     * Tell the user that the server was found at another address, and that the app uses it.
     */
    fun notifyServerMoved()

    /**
     * Tell the user that another server has the address of the known one, which can not be found.
     */
    fun notifyOtherServer(sessionId: SessionId)

    /**
     * Remove what [notifyOtherServer] has told, because it is not true any more.
     */
    fun dismissOtherServer(sessionId: SessionId)
}

@ContributesBinding(AppScope::class)
class DefaultServerMovedNotifier(
    @ApplicationContext private val context: Context,
    private val notificationManager: NotificationManagerCompat,
) : ServerMovedNotifier {
    override fun notifyServerMoved() {
        // Only the last one is true
        notify(MOVED_TAG, R.string.local_server_moved_title_android, R.string.local_server_moved_message_android)
    }

    override fun notifyOtherServer(sessionId: SessionId) {
        notify(otherServerTag(sessionId), R.string.local_server_other_title_android, R.string.local_server_other_message_android)
    }

    override fun dismissOtherServer(sessionId: SessionId) {
        notificationManager.cancel(otherServerTag(sessionId), 0)
    }

    private fun otherServerTag(sessionId: SessionId) = "LOCAL_SERVER_OTHER_$sessionId"

    private fun notify(tag: String, @StringRes title: Int, @StringRes message: Int) {
        // Always granted before Android 13
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Timber.d("Not allowed to notify")
            return
        }
        notificationManager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.local_server_channel_name_android))
                .build()
        )
        val openApp = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntentCompat.getActivity(context, 0, it, 0, false) }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(CommonDrawables.ic_notification)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(message))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(message)))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(tag, 0, notification)
    }

    private companion object {
        const val CHANNEL_ID = "local_server_channel"
        const val MOVED_TAG = "LOCAL_SERVER_MOVED"
    }
}
