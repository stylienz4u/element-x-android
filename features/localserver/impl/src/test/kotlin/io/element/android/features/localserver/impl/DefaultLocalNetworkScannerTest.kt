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
import android.net.Network
import android.net.NetworkCapabilities
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class DefaultLocalNetworkScannerTest {
    @Test
    fun `scan - finds what listens next to this device`() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val scanner = createScanner()
            val (addresses, duration) = measureTimedValue { runBlocking { scanner.scan(server.localPort).toList() } }
            assertThat(addresses).containsExactly(ServerAddress("127.0.0.1", server.localPort))
            assertThat(duration).isLessThan(10.seconds)
        }
    }

    @Test
    fun `scan - not on mobile data, through a VPN, with a public address, or without a network`() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            listOf(
                createScanner(NetworkCapabilities.TRANSPORT_CELLULAR),
                // A VPN also has the transport of the network below it, but the addresses are the ones of the VPN
                createScanner(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN),
                createScanner(ownAddress = "8.8.8.8"),
                createScanner(ownAddress = "fe80::1"),
                createScanner(hasNetwork = false),
            ).forEach { scanner ->
                assertThat(runBlocking { scanner.scan(server.localPort).toList() }).isEmpty()
            }
        }
    }

    @Test
    fun `neighbours - the other addresses of the network`() {
        val neighbours = neighbours("192.168.1.57", 24)
        assertThat(neighbours).hasSize(253)
        assertThat(neighbours.first()).isEqualTo("192.168.1.1")
        assertThat(neighbours.last()).isEqualTo("192.168.1.254")
        assertThat(neighbours).doesNotContain("192.168.1.57")
    }

    @Test
    fun `neighbours - only a part of a large network`() {
        val neighbours = neighbours("10.20.30.40", 8)
        assertThat(neighbours).hasSize(253)
        assertThat(neighbours.all { it.startsWith("10.20.30.") }).isTrue()
    }

    @Test
    fun `neighbours - small networks`() {
        assertThat(neighbours("192.168.1.201", 29)).containsExactly(
            "192.168.1.202",
            "192.168.1.203",
            "192.168.1.204",
            "192.168.1.205",
            "192.168.1.206",
        )
        assertThat(neighbours("192.168.1.201", 31)).isEmpty()
        assertThat(neighbours("192.168.1.201", 32)).isEmpty()
    }

    private fun neighbours(ownAddress: String, prefixLength: Int): List<String> {
        return DefaultLocalNetworkScanner.neighbours(InetAddress.getByName(ownAddress) as Inet4Address, prefixLength).map { it.hostAddress.orEmpty() }
    }

    private fun createScanner(
        vararg transports: Int = intArrayOf(NetworkCapabilities.TRANSPORT_WIFI),
        ownAddress: String = "127.0.0.2",
        hasNetwork: Boolean = true,
    ): DefaultLocalNetworkScanner {
        val network = mockk<Network>()
        val linkAddress = mockk<LinkAddress> {
            every { address } returns InetAddress.getByName(ownAddress)
            every { prefixLength } returns 24
        }
        val connectivityManager = mockk<ConnectivityManager> {
            every { activeNetwork } returns network.takeIf { hasNetwork }
            every { getNetworkCapabilities(network) } returns mockk { every { hasTransport(any()) } answers { firstArg<Int>() in transports } }
            every { getLinkProperties(network) } returns mockk { every { linkAddresses } returns listOf(linkAddress) }
        }
        return DefaultLocalNetworkScanner(
            context = mockk<Context> { every { getSystemService(ConnectivityManager::class.java) } returns connectivityManager },
            coroutineDispatchers = realDispatchers,
            localNetworkAddressClassifier = aClassifier,
        )
    }
}
