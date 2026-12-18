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
    fun `fromUrl - urls with an IPv4 address`() {
        assertThat(ServerAddress.fromUrl("http://192.168.1.5:8008")).isEqualTo(ServerAddress("192.168.1.5", 8008))
        assertThat(ServerAddress.fromUrl("http://192.168.1.5:8008/")).isEqualTo(ServerAddress("192.168.1.5", 8008))
        assertThat(ServerAddress.fromUrl("HTTP://10.0.0.1")).isEqualTo(ServerAddress("10.0.0.1", 80))
        assertThat(ServerAddress.fromUrl("https://192.168.1.5:8008/")).isEqualTo(ServerAddress("192.168.1.5", 8008))
        assertThat(ServerAddress.fromUrl("HTTPS://10.0.0.1")).isEqualTo(ServerAddress("10.0.0.1", 443))
    }

    @Test
    fun `fromUrl - everything else is not followed`() {
        listOf(
            "ftp://192.168.1.5:8008",
            "http://chat.local:8008",
            "https://chat.local:8008",
            "http://matrix.org",
            "https://matrix.org",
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
    fun `fromUserInput - what people enter to sign in`() {
        val address = ServerAddress("192.168.1.5", 8008)
        listOf(
            "http://192.168.1.5:8008",
            "https://192.168.1.5:8008",
            "192.168.1.5:8008",
            "192.168.1.5:8008/",
            "  http://192.168.1.5:8008/ ",
        ).forEach { input ->
            assertThat(ServerAddress.fromUserInput(input)).isEqualTo(address)
        }
    }

    @Test
    fun `fromUserInput - everything else is left to the usual sign in`() {
        listOf(
            "matrix.org",
            "chat.local:8008",
            "https://matrix.org",
            "192.168.1.5",
            "192.168.1.256:8008",
            "192.168.1.5:99999",
            "192.168.1.5:8008/path",
            "user@192.168.1.5:8008",
            "",
        ).forEach { input ->
            assertThat(ServerAddress.fromUserInput(input)).isNull()
        }
    }

    @Test
    fun `url and toString`() {
        val address = ServerAddress("192.168.1.5", 8008)
        assertThat(address.url).isEqualTo("https://192.168.1.5:8008/")
        assertThat(address.toString()).isEqualTo("192.168.1.5:8008")
        assertThat(ServerAddress.fromUrl(address.url)).isEqualTo(address)
    }
}
