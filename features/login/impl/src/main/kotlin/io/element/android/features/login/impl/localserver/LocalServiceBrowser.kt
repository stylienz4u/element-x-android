/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.services.toolbox.api.sdk.BuildVersionSdkIntProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.net.Inet4Address
import java.net.InetAddress
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

/**
 * A service announced on the local network. All of it is chosen by the announcer, so none of it can be trusted.
 */
data class LocalService(
    val name: String,
    val host: String,
    val port: Int,
)

interface LocalServiceBrowser {
    /**
     * The services of type [serviceType] (for instance `_http._tcp`) which are currently announced, using DNS-SD.
     * Browsing uses the network until the flow is cancelled.
     */
    fun browse(serviceType: String): Flow<List<LocalService>>
}

@ContributesBinding(AppScope::class)
class DefaultLocalServiceBrowser(
    @ApplicationContext private val context: Context,
    private val buildVersionSdkIntProvider: BuildVersionSdkIntProvider,
) : LocalServiceBrowser {
    private sealed interface Change {
        data class Resolved(val service: LocalService) : Change
        data class Lost(val name: String) : Change
    }

    override fun browse(serviceType: String): Flow<List<LocalService>> = changes(serviceType)
        .scan(emptyMap<String, LocalService>()) { services, change ->
            when (change) {
                is Change.Resolved -> services + (change.service.name to change.service)
                is Change.Lost -> services - change.name
            }
        }
        .map { it.values.toList() }

    private fun changes(serviceType: String): Flow<Change> = callbackFlow {
        val nsdManager = context.getSystemService(NsdManager::class.java)
        // Before Android 14, resolving a second service while the first one is being resolved fails
        val resolveMutex = Mutex()
        val resolveJobs = mutableMapOf<String, Job>()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName
                if (resolveJobs.size >= MAX_SERVICES && name !in resolveJobs) return
                resolveJobs.remove(name)?.cancel()
                resolveJobs[name] = launch {
                    if (buildVersionSdkIntProvider.isAtLeast(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)) {
                        nsdManager.serviceUpdates(serviceInfo).collect { service -> send(Change.Resolved(service)) }
                    } else {
                        resolveMutex.withLock { nsdManager.resolveWithRetry(serviceInfo) }
                            ?.let { service -> send(Change.Resolved(service)) }
                    }
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                resolveJobs.remove(serviceInfo.serviceName)?.cancel()
                trySend(Change.Lost(serviceInfo.serviceName))
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Timber.w("Unable to browse local services, error $errorCode")
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Timber.w("Unable to stop browsing local services, error $errorCode")
            }

            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
        }
        nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            ignoreIfNotRegistered { nsdManager.stopServiceDiscovery(listener) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun NsdManager.serviceUpdates(serviceInfo: NsdServiceInfo): Flow<LocalService> = callbackFlow {
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                serviceInfo.toLocalService(serviceInfo.hostAddresses)?.let { trySend(it) }
            }

            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                Timber.w("Unable to resolve a local service, error $errorCode")
                close()
            }

            // Also reported by the DiscoveryListener
            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        registerServiceInfoCallback(serviceInfo, Runnable::run, callback)
        awaitClose {
            ignoreIfNotRegistered { unregisterServiceInfoCallback(callback) }
        }
    }

    private suspend fun NsdManager.resolveWithRetry(serviceInfo: NsdServiceInfo): LocalService? {
        repeat(RESOLVE_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(1.seconds)
            resolve(serviceInfo)?.let { return it }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private suspend fun NsdManager.resolve(serviceInfo: NsdServiceInfo): LocalService? = suspendCancellableCoroutine { continuation ->
        val listener = object : NsdManager.ResolveListener {
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                continuation.resume(serviceInfo.toLocalService(listOfNotNull(serviceInfo.host)))
            }

            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Timber.w("Unable to resolve a local service, error $errorCode")
                continuation.resume(null)
            }
        }
        resolveService(serviceInfo, listener)
    }

    private fun NsdServiceInfo.toLocalService(addresses: List<InetAddress>): LocalService? {
        val host = addresses.firstNotNullOfOrNull { (it as? Inet4Address)?.hostAddress } ?: return null
        return LocalService(name = serviceName, host = host, port = port)
    }

    /**
     * Depending on the Android version, stopping something that failed to start throws.
     */
    private fun ignoreIfNotRegistered(block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            Timber.d(e, "Was not registered")
        }
    }

    private companion object {
        // Do not let a misbehaving device on the network keep this one busy
        const val MAX_SERVICES = 20
        const val RESOLVE_ATTEMPTS = 3
    }
}
