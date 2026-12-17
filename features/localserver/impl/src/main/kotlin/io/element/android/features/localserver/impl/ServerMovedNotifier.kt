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
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.designsystem.utils.CommonDrawables
import io.element.android.libraries.di.annotations.ApplicationContext
import timber.log.Timber

interface ServerMovedNotifier {
    /**
     * Tell the user that the server was found at another address, and that the app uses it.
     */
    fun notifyServerMoved()
}

@ContributesBinding(AppScope::class)
class DefaultServerMovedNotifier(
    @ApplicationContext private val context: Context,
    private val notificationManager: NotificationManagerCompat,
) : ServerMovedNotifier {
    override fun notifyServerMoved() {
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
            .setContentTitle(context.getString(R.string.local_server_moved_title_android))
            .setContentText(context.getString(R.string.local_server_moved_message_android))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(NOTIFICATION_TAG, 0, notification)
    }

    private companion object {
        const val CHANNEL_ID = "local_server_channel"
        const val NOTIFICATION_TAG = "LOCAL_SERVER_MOVED"
    }
}
