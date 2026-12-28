/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)
@file:Suppress("DEPRECATION")

package io.element.android.features.localserver.impl

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.localserver.api.LocalService
import io.element.android.services.toolbox.test.sdk.FakeBuildVersionSdkIntProvider
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.net.InetAddress
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val A_TYPE = "_matrix-client._tcp"

class DefaultLocalServiceBrowserTest : RobolectricTest() {
    private val discoveryListener: CapturingSlot<NsdManager.DiscoveryListener> = slot()
    private val resolveListeners = mutableListOf<NsdManager.ResolveListener>()
    private val infoCallbacks = mutableListOf<NsdManager.ServiceInfoCallback>()
    private val nsdManager = mockk<NsdManager>(relaxUnitFun = true) {
        every { discoverServices(A_TYPE, NsdManager.PROTOCOL_DNS_SD, capture(discoveryListener)) } returns Unit
        every { resolveService(any(), capture(resolveListeners)) } returns Unit
        every { registerServiceInfoCallback(any<NsdServiceInfo>(), any(), capture(infoCallbacks)) } returns Unit
    }

    @Test
    fun `Android 13 - services are resolved one at a time`() = runTest {
        createBrowser(sdkInt = 33).browse(A_TYPE).test {
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            discoveryListener.captured.onServiceFound(aServiceInfo("A"))
            discoveryListener.captured.onServiceFound(aServiceInfo("B"))
            runCurrent()
            // The second one has to wait
            assertThat(resolveListeners).hasSize(1)
            resolveListeners[0].onServiceResolved(aServiceInfo("A", "192.168.1.1"))
            assertThat(awaitItem()).containsExactly(LocalService("A", "192.168.1.1", 8008))
            runCurrent()
            assertThat(resolveListeners).hasSize(2)
            resolveListeners[1].onServiceResolved(aServiceInfo("B", "192.168.1.2"))
            assertThat(awaitItem().map { it.name }).containsExactly("A", "B")
        }
    }

    @Test
    fun `Android 13 - resolving is tried again after a failure, until the service is lost`() = runTest {
        createBrowser(sdkInt = 33).browse(A_TYPE).test {
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            discoveryListener.captured.onServiceFound(aServiceInfo("A"))
            discoveryListener.captured.onServiceFound(aServiceInfo("B"))
            // Android fails like this while it is still busy with a search from before
            repeat(10) {
                advanceTimeBy(1.minutes)
                resolveListeners.last().onResolveFailed(aServiceInfo("any"), NsdManager.FAILURE_ALREADY_ACTIVE)
            }
            discoveryListener.captured.onServiceLost(aServiceInfo("B"))
            assertThat(awaitItem()).isEmpty()
            advanceTimeBy(1.minutes)
            resolveListeners.last().onServiceResolved(aServiceInfo("A", "192.168.1.1"))
            assertThat(awaitItem()).containsExactly(LocalService("A", "192.168.1.1", 8008))
            val attempts = resolveListeners.size
            advanceTimeBy(1.hours)
            assertThat(resolveListeners).hasSize(attempts)
        }
    }

    @Test
    fun `Android 13 - a service which is never resolved does not block the others`() = runTest {
        createBrowser(sdkInt = 33).browse(A_TYPE).test {
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            // This device has left the network without a word, Android never answers
            discoveryListener.captured.onServiceFound(aServiceInfo("Gone"))
            discoveryListener.captured.onServiceFound(aServiceInfo("A"))
            runCurrent()
            assertThat(resolveListeners).hasSize(1)
            advanceTimeBy(6.seconds)
            assertThat(resolveListeners).hasSize(2)
            resolveListeners[1].onServiceResolved(aServiceInfo("A", "192.168.1.1"))
            assertThat(awaitItem()).containsExactly(LocalService("A", "192.168.1.1", 8008))
        }
    }

    @Test
    fun `Android 14 - services are followed until they are lost`() = runTest {
        createBrowser(sdkInt = 34).browse(A_TYPE).test {
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            discoveryListener.captured.onServiceFound(aServiceInfo("A"))
            runCurrent()
            infoCallbacks.single().onServiceUpdated(aServiceInfo("A", "192.168.1.1"))
            assertThat(awaitItem()).containsExactly(LocalService("A", "192.168.1.1", 8008))
            // The server moved to another address
            infoCallbacks.single().onServiceUpdated(aServiceInfo("A", "192.168.1.9"))
            assertThat(awaitItem()).containsExactly(LocalService("A", "192.168.1.9", 8008))
            discoveryListener.captured.onServiceLost(aServiceInfo("A"))
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            verify { nsdManager.unregisterServiceInfoCallback(infoCallbacks.single()) }
            assertThat(resolveListeners).isEmpty()
        }
    }

    @Test
    fun `services without an IPv4 address are ignored`() = runTest {
        createBrowser(sdkInt = 34).browse(A_TYPE).test {
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            discoveryListener.captured.onServiceFound(aServiceInfo("A"))
            runCurrent()
            infoCallbacks.single().onServiceUpdated(aServiceInfo("A", "fe80::1"))
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `the number of services is limited`() = runTest {
        createBrowser(sdkInt = 34).browse(A_TYPE).test {
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            repeat(500) { discoveryListener.captured.onServiceFound(aServiceInfo("Service $it")) }
            runCurrent()
            assertThat(infoCallbacks).hasSize(20)
        }
    }

    @Test
    fun `browsing stops when the flow is cancelled`() = runTest {
        createBrowser(sdkInt = 34).browse(A_TYPE).test {
            awaitItem()
            runCurrent()
            discoveryListener.captured.onServiceFound(aServiceInfo("A"))
            runCurrent()
        }
        runCurrent()
        verify(exactly = 1) { nsdManager.stopServiceDiscovery(discoveryListener.captured) }
        verify(exactly = 1) { nsdManager.unregisterServiceInfoCallback(infoCallbacks.single()) }
    }

    @Test
    fun `a failure to start does not crash, even if stopping throws, and is tried again`() = runTest {
        every { nsdManager.stopServiceDiscovery(any()) } throws IllegalArgumentException("listener not registered")
        createBrowser(sdkInt = 34).browse(A_TYPE).test {
            assertThat(awaitItem()).isEmpty()
            runCurrent()
            discoveryListener.captured.onStartDiscoveryFailed(A_TYPE, NsdManager.FAILURE_INTERNAL_ERROR)
            runCurrent()
            verify(exactly = 1) { nsdManager.discoverServices(A_TYPE, NsdManager.PROTOCOL_DNS_SD, any<NsdManager.DiscoveryListener>()) }
            advanceTimeBy(6.seconds)
            verify(exactly = 2) { nsdManager.discoverServices(A_TYPE, NsdManager.PROTOCOL_DNS_SD, any<NsdManager.DiscoveryListener>()) }
            assertThat(awaitItem()).isEmpty()
            discoveryListener.captured.onServiceFound(aServiceInfo("A"))
            runCurrent()
            infoCallbacks.single().onServiceUpdated(aServiceInfo("A", "192.168.1.1"))
            assertThat(awaitItem()).containsExactly(LocalService("A", "192.168.1.1", 8008))
        }
    }

    private fun createBrowser(sdkInt: Int) = DefaultLocalServiceBrowser(
        context = mockk<Context> { every { getSystemService(NsdManager::class.java) } returns nsdManager },
        buildVersionSdkIntProvider = FakeBuildVersionSdkIntProvider(sdkInt),
    )

    private fun aServiceInfo(name: String, address: String? = null) = NsdServiceInfo().apply {
        serviceName = name
        serviceType = A_TYPE
        port = 8008
        host = address?.let { InetAddress.getByName(it) }
    }
}
