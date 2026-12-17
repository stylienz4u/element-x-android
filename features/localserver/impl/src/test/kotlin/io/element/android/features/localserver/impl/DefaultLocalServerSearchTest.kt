/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.localserver.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.features.localserver.api.LocalService
import io.element.android.features.localserver.test.FakeLocalServiceBrowser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

private val aServer = ServerIdentity("chat.internal", "its key")
private val anotherServer = ServerIdentity("chat.internal", "another key")
private val anAddress = ServerAddress("192.168.1.9", 8008)
private val anotherAddress = ServerAddress("192.168.1.66", 8008)

class DefaultLocalServerSearchTest {
    private val probe = FakeServerIdentityProbe()

    @Test
    fun `find - the server announces itself`() = runTest {
        probe.identities[anAddress] = aServer
        val browser = aBrowser(aService("192.168.1.9"))
        val scanner = FakeLocalNetworkScanner()
        assertThat(createSearch(browser, scanner).find(aServer, 8008, 8.seconds)).isEqualTo(anAddress)
        assertThat(browser.browsedTypes).containsExactly("_matrix-client._tcp")
        assertThat(currentTime).isEqualTo(0)
        // No need to try all the addresses
        assertThat(scanner.scannedPorts).isEmpty()
    }

    @Test
    fun `find - the port can change too when it is announced`() = runTest {
        val newPort = ServerAddress("192.168.1.9", 9009)
        probe.identities[newPort] = aServer
        assertThat(createSearch(aBrowser(aService("192.168.1.9", 9009))).find(aServer, 8008, 8.seconds)).isEqualTo(newPort)
    }

    @Test
    fun `find - announcing the name of the server is not enough`() = runTest {
        probe.identities[anotherAddress] = anotherServer
        probe.identities[anAddress] = aServer
        val browser = aBrowser(aService(anotherAddress.host), aService("192.168.1.70"), aService(anAddress.host))
        assertThat(createSearch(browser).find(aServer, 8008, 8.seconds)).isEqualTo(anAddress)
    }

    @Test
    fun `find - gives up when only other servers answer`() = runTest {
        probe.identities[anotherAddress] = anotherServer
        val search = createSearch(aBrowser(aService(anotherAddress.host)), FakeLocalNetworkScanner(listOf(anotherAddress)))
        assertThat(search.find(aServer, 8008, 8.seconds)).isNull()
        assertThat(currentTime).isEqualTo(8_000)
    }

    @Test
    fun `find - tries the addresses around when nothing is announced`() = runTest {
        probe.identities[anAddress] = aServer
        val scanner = FakeLocalNetworkScanner(listOf(anotherAddress, anAddress))
        assertThat(createSearch(scanner = scanner).find(aServer, 8008, 8.seconds)).isEqualTo(anAddress)
        assertThat(scanner.scannedPorts).containsExactly(8008)
        assertThat(currentTime).isEqualTo(2_000)
    }

    @Test
    fun `find - the server announces itself a bit later`() = runTest {
        probe.identities[anAddress] = aServer
        val browser = aBrowser()
        val result = async { createSearch(browser).find(aServer, 8008, 8.seconds) }
        advanceTimeBy(5_000)
        browser.services.value = listOf(aService(anAddress.host))
        assertThat(result.await()).isEqualTo(anAddress)
    }

    @Test
    fun `find - the server is announced before it answers`() = runTest {
        val result = async { createSearch(aBrowser(aService(anAddress.host))).find(aServer, 8008, 60.seconds) }
        advanceTimeBy(20_000)
        // Asked again every 3 seconds, not more
        assertThat(probe.probed).hasSize(7)
        probe.identities[anAddress] = aServer
        assertThat(result.await()).isEqualTo(anAddress)
        assertThat(currentTime).isLessThan(24_000)
    }

    @Test
    fun `find - another server which stays on the network is asked less often`() = runTest {
        probe.identities[anotherAddress] = anotherServer
        assertThat(createSearch(aBrowser(aService(anotherAddress.host))).find(aServer, 8008, 256.seconds)).isNull()
        // 10 times every 3 seconds, then every 30 seconds
        assertThat(probe.probed).hasSize(17)
    }

    @Test
    fun `find - the addresses around are tried only once`() = runTest {
        val scanner = FakeLocalNetworkScanner(listOf(anotherAddress))
        assertThat(createSearch(scanner = scanner).find(aServer, 8008, 60.seconds)).isNull()
        assertThat(scanner.scannedPorts).hasSize(1)
        assertThat(probe.probed).containsExactly(anotherAddress)
    }

    @Test
    fun `find - addresses out of the local network are never contacted`() = runTest {
        val search = createSearch(aBrowser(aService("8.8.8.8"), aService("192.168.1.9", 0), aService("evil.example.org")))
        assertThat(search.find(aServer, 8008, 8.seconds)).isNull()
        assertThat(probe.probed).isEmpty()
    }

    private fun aService(host: String, port: Int = 8008) = LocalService(name = "Office $host", host = host, port = port)

    private fun aBrowser(vararg services: LocalService) = FakeLocalServiceBrowser(MutableStateFlow(services.toList()))

    @Suppress("UnusedReceiverParameter")
    private fun TestScope.createSearch(
        browser: FakeLocalServiceBrowser = aBrowser(),
        scanner: FakeLocalNetworkScanner = FakeLocalNetworkScanner(),
    ) = DefaultLocalServerSearch(
        localServiceBrowser = browser,
        localNetworkScanner = scanner,
        localNetworkAddressClassifier = aClassifier,
        serverIdentityProbe = probe,
    )
}
