/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.unifiedpush

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DefaultUnifiedPushGatewayUrlResolverTest {
    @Test
    fun `resolve ErrorInvalidUrl returns the default gateway`() {
        val sut = createDefaultUnifiedPushGatewayUrlResolver()
        val result = sut.resolve(
            gatewayResult = UnifiedPushGatewayResolverResult.ErrorInvalidUrl,
            instance = "",
        )
        assertThat(result).isEqualTo(A_UNIFIED_PUSH_GATEWAY)
    }

    @Test
    fun `resolve NoMatrixGateway returns the default gateway`() {
        val sut = createDefaultUnifiedPushGatewayUrlResolver()
        val result = sut.resolve(
            gatewayResult = UnifiedPushGatewayResolverResult.NoMatrixGateway,
            instance = "",
        )
        assertThat(result).isEqualTo(A_UNIFIED_PUSH_GATEWAY)
    }

    @Test
    fun `resolve Success returns the url`() {
        val sut = createDefaultUnifiedPushGatewayUrlResolver()
        val result = sut.resolve(
            gatewayResult = UnifiedPushGatewayResolverResult.Success("aUrl"),
            instance = "",
        )
        assertThat(result).isEqualTo("aUrl")
    }

    @Test
    fun `resolve Error returns the current url when available`() {
        val sut = createDefaultUnifiedPushGatewayUrlResolver(
            unifiedPushStore = FakeUnifiedPushStore(
                getPushGatewayResult = { instance ->
                    assertThat(instance).isEqualTo("instance")
                    "aCurrentUrl"
                },
            )
        )
        val result = sut.resolve(
            gatewayResult = UnifiedPushGatewayResolverResult.Error("aUrl"),
            instance = "instance",
        )
        assertThat(result).isEqualTo("aCurrentUrl")
    }

    @Test
    fun `resolve Error returns the default gateway url if no current url is available`() {
        val sut = createDefaultUnifiedPushGatewayUrlResolver(
            unifiedPushStore = FakeUnifiedPushStore(
                getPushGatewayResult = { instance ->
                    assertThat(instance).isEqualTo("instance")
                    null
                },
            )
        )
        val result = sut.resolve(
            gatewayResult = UnifiedPushGatewayResolverResult.Error("aUrl"),
            instance = "instance",
        )
        assertThat(result).isEqualTo(FakeDefaultPushGatewayHttpUrlProvider().provide())
    }

    @Test
    fun `resolve Error returns the gateway of the distributor when it is on a private network`() {
        val sut = createDefaultUnifiedPushGatewayUrlResolver(
            unifiedPushStore = FakeUnifiedPushStore(
                // A gateway on the internet, or on a previous local address, cannot deliver to this one
                getPushGatewayResult = { "aCurrentUrl" },
            )
        )
        listOf(
            "http://10.0.0.1/_matrix/push/v1/notify",
            "http://172.16.0.1/_matrix/push/v1/notify",
            "http://172.31.255.254/_matrix/push/v1/notify",
            "http://192.168.1.57:8009/_matrix/push/v1/notify",
            "https://192.168.1.57/_matrix/push/v1/notify",
        ).forEach { gateway ->
            val result = sut.resolve(
                gatewayResult = UnifiedPushGatewayResolverResult.Error(gateway),
                instance = "instance",
            )
            assertThat(result).isEqualTo(gateway)
        }
    }

    @Test
    fun `resolve Error does not trust a gateway which is not on a private network`() {
        val sut = createDefaultUnifiedPushGatewayUrlResolver(
            unifiedPushStore = FakeUnifiedPushStore(
                getPushGatewayResult = { null },
            )
        )
        listOf(
            "http://8.8.8.8/_matrix/push/v1/notify",
            "http://172.15.0.1/_matrix/push/v1/notify",
            "http://172.32.0.1/_matrix/push/v1/notify",
            "http://192.169.1.1/_matrix/push/v1/notify",
            "https://10.0.0.1.example.com/_matrix/push/v1/notify",
            "https://192.168.1.57@example.com/_matrix/push/v1/notify",
            "https://example.com/192.168.1.57/_matrix/push/v1/notify",
            "",
        ).forEach { gateway ->
            val result = sut.resolve(
                gatewayResult = UnifiedPushGatewayResolverResult.Error(gateway),
                instance = "instance",
            )
            assertThat(result).isEqualTo(FakeDefaultPushGatewayHttpUrlProvider().provide())
        }
    }

    private fun createDefaultUnifiedPushGatewayUrlResolver(
        unifiedPushStore: UnifiedPushStore = FakeUnifiedPushStore(),
        defaultPushGatewayHttpUrlProvider: DefaultPushGatewayHttpUrlProvider = FakeDefaultPushGatewayHttpUrlProvider(),
    ) = DefaultUnifiedPushGatewayUrlResolver(
        unifiedPushStore = unifiedPushStore,
        defaultPushGatewayHttpUrlProvider = defaultPushGatewayHttpUrlProvider,
    )
}
