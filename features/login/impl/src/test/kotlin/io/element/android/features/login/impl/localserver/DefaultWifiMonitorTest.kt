/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultWifiMonitorTest : RobolectricTest() {
    private val request = slot<NetworkRequest>()
    private val callback = slot<ConnectivityManager.NetworkCallback>()
    private val connectivityManager = mockk<ConnectivityManager>(relaxUnitFun = true) {
        every { registerNetworkCallback(capture(request), capture(callback)) } returns Unit
    }
    private val wifiMonitor = DefaultWifiMonitor(
        context = mockk<Context> { every { getSystemService(ConnectivityManager::class.java) } returns connectivityManager },
    )

    @Test
    fun `isConnected - follows the networks`() = runTest {
        val wifi = mockk<Network>()
        val ethernet = mockk<Network>()
        wifiMonitor.isConnected().test {
            assertThat(awaitItem()).isFalse()
            callback.captured.onAvailable(wifi)
            assertThat(awaitItem()).isTrue()
            callback.captured.onAvailable(ethernet)
            callback.captured.onLost(wifi)
            expectNoEvents()
            callback.captured.onLost(ethernet)
            assertThat(awaitItem()).isFalse()
        }
        verify { connectivityManager.unregisterNetworkCallback(callback.captured) }
    }

    @Test
    fun `isConnected - does not require internet access`() = runTest {
        wifiMonitor.isConnected().test {
            awaitItem()
            assertThat(request.captured.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)).isTrue()
            assertThat(request.captured.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)).isFalse()
            assertThat(request.captured.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)).isFalse()
        }
    }
}
