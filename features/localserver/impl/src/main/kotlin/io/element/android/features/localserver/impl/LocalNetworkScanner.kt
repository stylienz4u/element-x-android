/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.NetworkCapabilities
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.androidutils.network.LocalNetworkAddressClassifier
import io.element.android.libraries.androidutils.network.LocalNetworkClassification
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.di.annotations.ApplicationContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import timber.log.Timber
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

interface LocalNetworkScanner {
    /**
     * The addresses next to the one of this device, on the current Wi-Fi or wired network, where something accepts connections on [port].
     */
    fun scan(port: Int): Flow<ServerAddress>
}

@ContributesBinding(AppScope::class)
class DefaultLocalNetworkScanner(
    @ApplicationContext private val context: Context,
    private val coroutineDispatchers: CoroutineDispatchers,
    private val localNetworkAddressClassifier: LocalNetworkAddressClassifier,
) : LocalNetworkScanner {
    override fun scan(port: Int): Flow<ServerAddress> = flow {
        val ownAddress = ownAddress() ?: return@flow
        neighbours(ownAddress.address as Inet4Address, ownAddress.prefixLength)
            .chunked(BATCH_SIZE)
            .forEach { hosts -> emitOpen(hosts.map { InetSocketAddress(it, port) }) }
    }.flowOn(coroutineDispatchers.io)

    private suspend fun ownAddress(): LinkAddress? {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivityManager.activeNetwork ?: return null
        val isLocalNetwork = connectivityManager.getNetworkCapabilities(network)?.run {
            // Through a VPN, the addresses around are not the ones of the local network
            !hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }
        if (isLocalNetwork != true) return null
        return connectivityManager.getLinkProperties(network)?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address }
            // Some networks give public addresses to their devices. Do not try the ones next to them.
            ?.takeIf { localNetworkAddressClassifier.classify("http://${it.address.hostAddress}") == LocalNetworkClassification.LocalIp }
    }

    private suspend fun FlowCollector<ServerAddress>.emitOpen(addresses: List<InetSocketAddress>) {
        Selector.open().use { selector ->
            try {
                addresses.filter { selector.connect(it) }.forEach { emit(it.toServerAddress()) }
                val deadline = TimeSource.Monotonic.markNow() + CONNECT_TIMEOUT
                while (selector.keys().any { it.isValid } && deadline.hasNotPassedNow()) {
                    currentCoroutineContext().ensureActive()
                    selector.select(POLL_INTERVAL.inWholeMilliseconds)
                    val ready = selector.selectedKeys().toList()
                    selector.selectedKeys().clear()
                    ready.filter { it.finishConnect() }
                        .forEach { emit((it.attachment() as InetSocketAddress).toServerAddress()) }
                }
            } finally {
                selector.keys().forEach { it.channel().close() }
            }
        }
    }

    private fun InetSocketAddress.toServerAddress() = ServerAddress(address.hostAddress.orEmpty(), port)

    /**
     * @return true if it is connected already, else the selector tells when it is.
     */
    private fun Selector.connect(address: InetSocketAddress): Boolean {
        val channel = SocketChannel.open()
        return try {
            channel.configureBlocking(false)
            val isConnected = channel.connect(address)
            if (isConnected) channel.close() else channel.register(this, SelectionKey.OP_CONNECT, address)
            isConnected
        } catch (e: IOException) {
            Timber.d("Unable to reach an address: ${e.message}")
            channel.close()
            false
        }
    }

    private fun SelectionKey.finishConnect(): Boolean = try {
        (channel() as SocketChannel).use { it.finishConnect() }
    } catch (_: IOException) {
        // Nothing listens there
        false
    }

    companion object {
        private const val BATCH_SIZE = 128

        // Long enough for a second attempt of the system to find a device which was asleep
        private val CONNECT_TIMEOUT = 1_500.milliseconds
        private val POLL_INTERVAL = 100.milliseconds

        // Do not look further than the 254 closest addresses, even in a larger network
        private const val MIN_PREFIX_LENGTH = 24

        internal fun neighbours(ownAddress: Inet4Address, prefixLength: Int): List<InetAddress> {
            val own = ByteBuffer.wrap(ownAddress.address).int
            val hostBits = Int.SIZE_BITS - prefixLength.coerceIn(MIN_PREFIX_LENGTH, Int.SIZE_BITS)
            val size = 1 shl hostBits
            val first = own and (size - 1).inv()
            // Without the address of the network and the one for broadcasts
            return (1 until size - 1)
                .map { first + it }
                .filter { it != own }
                .map { InetAddress.getByAddress(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(it).array()) }
        }
    }
}
