/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.login.impl.localserver

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.localserver.api.LocalService
import io.element.android.features.localserver.api.LocalServiceBrowser
import io.element.android.features.localserver.api.WifiMonitor
import io.element.android.features.localserver.test.FakeLocalServiceBrowser
import io.element.android.features.localserver.test.FakeWifiMonitor
import io.element.android.libraries.androidutils.network.DefaultLocalNetworkAddressClassifier
import io.element.android.libraries.androidutils.network.DnsResolver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.net.InetAddress
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class DefaultLocalServerFinderTest {
    @Test
    fun `search - reports when the device is not on Wi-Fi, and searches once it is`() = runTest {
        val wifiMonitor = FakeWifiMonitor(MutableStateFlow(false))
        val browser = FakeLocalServiceBrowser()
        createFinder(wifiMonitor = wifiMonitor, browser = browser).search().test {
            assertThat(awaitItem()).isEqualTo(LocalServerSearch.NotOnWifi)
            assertThat(browser.browsedTypes).isEmpty()
            wifiMonitor.isConnected.value = true
            assertThat(awaitItem()).isEqualTo(LocalServerSearch.Results(emptyList()))
            assertThat(browser.browsedTypes).containsExactly("_matrix-client._tcp")
            wifiMonitor.isConnected.value = false
            assertThat(awaitItem()).isEqualTo(LocalServerSearch.NotOnWifi)
        }
    }

    @Test
    fun `search - a server is checked when found, and then regularly`() = runTest {
        val probe = FakeMatrixServerProbe { _, _ -> 12.milliseconds }
        createFinder(browser = aBrowser(aService()), probe = probe).search().test {
            assertThat(awaitServers()).containsExactly(
                LocalServer(name = "Office", address = "192.168.1.57:8008", url = "http://192.168.1.57:8008", health = LocalServerHealth.Checking)
            )
            assertThat(awaitServers().single().health).isEqualTo(LocalServerHealth.Reachable(12))
            probe.result = { _, _ -> null }
            assertThat(awaitServers().single().health).isEqualTo(LocalServerHealth.Unreachable)
            probe.result = { _, _ -> 30.milliseconds }
            assertThat(awaitServers().single().health).isEqualTo(LocalServerHealth.Reachable(30))
        }
    }

    @Test
    fun `search - a server which is no longer announced is removed`() = runTest {
        val browser = aBrowser(aService())
        createFinder(browser = browser).search().test {
            assertThat(awaitServers()).hasSize(1)
            browser.services.value = emptyList()
            var servers = awaitServers()
            while (servers.isNotEmpty()) servers = awaitServers()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `search - several servers are sorted by name`() = runTest {
        val servers = firstServers(aService(name = "Workshop", host = "10.0.0.2"), aService(name = "Office", host = "10.0.0.1"))
        assertThat(servers.map { it.name }).containsExactly("Office", "Workshop").inOrder()
    }

    @Test
    fun `search - the same server announced twice is listed once`() = runTest {
        assertThat(firstServers(aService(name = "Office"), aService(name = "Office (2)"))).hasSize(1)
    }

    @Test
    fun `search - addresses which are not on the local network are ignored`() = runTest {
        val servers = firstServers(
            aService(name = "1", host = "8.8.8.8"),
            aService(name = "2", host = "172.32.0.1"),
            aService(name = "3", host = "192.169.1.1"),
            aService(name = "4", host = "10.1.2.3"),
        )
        assertThat(servers.map { it.address }).containsExactly("10.1.2.3:8008")
    }

    @Test
    fun `search - invalid ports are ignored`() = runTest {
        val servers = firstServers(aService(port = 0), aService(port = -1), aService(port = 65_536), aService(port = 65_535), aService(port = 1))
        assertThat(servers.map { it.address }).containsExactly("192.168.1.57:65535", "192.168.1.57:1")
    }

    @Test
    fun `search - invisible characters are removed from the name`() = runTest {
        assertThat(firstServers(aService(name = "‮Of​fice\n")).single().name).isEqualTo("Office")
    }

    @Test
    fun `search - the address is the name of a server without a visible name`() = runTest {
        assertThat(firstServers(aService(name = " ​ ")).single().name).isEqualTo("192.168.1.57")
    }

    private suspend fun firstServers(vararg services: LocalService): List<LocalServer> {
        return (createFinder(browser = aBrowser(*services)).search().first() as LocalServerSearch.Results).servers
    }

    private suspend fun ReceiveTurbine<LocalServerSearch>.awaitServers() = (awaitItem() as LocalServerSearch.Results).servers

    private fun aBrowser(vararg services: LocalService) = FakeLocalServiceBrowser(MutableStateFlow(services.toList()))

    private fun aService(name: String = "Office", host: String = "192.168.1.57", port: Int = 8008) = LocalService(name = name, host = host, port = port)

    private fun createFinder(
        wifiMonitor: WifiMonitor = FakeWifiMonitor(),
        browser: LocalServiceBrowser = FakeLocalServiceBrowser(),
        probe: MatrixServerProbe = FakeMatrixServerProbe { _, _ -> Duration.ZERO },
    ) = DefaultLocalServerFinder(
        wifiMonitor = wifiMonitor,
        localServiceBrowser = browser,
        matrixServerProbe = probe,
        // Use the real classifier, it is what keeps the password on the local network. No request is made for an ip address.
        localNetworkAddressClassifier = DefaultLocalNetworkAddressClassifier(
            dnsResolver = object : DnsResolver {
                override suspend fun resolve(host: String) = listOf(InetAddress.getByName(host))
            }
        ),
    )
}
