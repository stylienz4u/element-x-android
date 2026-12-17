/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ServerAddressTest {
    @Test
    fun `fromUrl - http urls with an IPv4 address`() {
        assertThat(ServerAddress.fromUrl("http://192.168.1.5:8008")).isEqualTo(ServerAddress("192.168.1.5", 8008))
        assertThat(ServerAddress.fromUrl("http://192.168.1.5:8008/")).isEqualTo(ServerAddress("192.168.1.5", 8008))
        assertThat(ServerAddress.fromUrl("HTTP://10.0.0.1")).isEqualTo(ServerAddress("10.0.0.1", 80))
    }

    @Test
    fun `fromUrl - everything else is not followed`() {
        listOf(
            "https://192.168.1.5:8008",
            "http://chat.local:8008",
            "http://matrix.org",
            "http://[fe80::1]:8008",
            "http://192.168.1.256:8008",
            "http://192.168.1:8008",
            "http://99999999999.1.1.1",
            "http://192.168.1.5:0",
            "http://192.168.1.5:65536",
            "192.168.1.5:8008",
            "http://",
            "not a url",
            "",
        ).forEach { url ->
            assertThat(ServerAddress.fromUrl(url)).isNull()
        }
    }

    @Test
    fun `url and toString`() {
        val address = ServerAddress("192.168.1.5", 8008)
        assertThat(address.url).isEqualTo("http://192.168.1.5:8008/")
        assertThat(address.toString()).isEqualTo("192.168.1.5:8008")
        assertThat(ServerAddress.fromUrl(address.url)).isEqualTo(address)
    }
}
