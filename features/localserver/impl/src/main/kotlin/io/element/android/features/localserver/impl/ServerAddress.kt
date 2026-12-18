/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import io.element.android.libraries.core.data.tryOrNull
import java.net.URI

/**
 * Where a server on the local network listens. [host] is always an IPv4 address: a name keeps working when the address behind it changes.
 */
data class ServerAddress(
    val host: String,
    val port: Int,
) {
    /**
     * A server which can be found again has proven who it is, and is always reached with its own certificate, see [ServerIdentityProbe].
     */
    val url = "https://$host:$port/"

    override fun toString() = "$host:$port"

    companion object {
        private const val DEFAULT_HTTP_PORT = 80
        private const val DEFAULT_HTTPS_PORT = 443
        private const val MAX_PORT = 65_535
        private val ipv4Regex = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
        private val hostAndPortRegex = Regex("""([\d.]+):(\d{1,5})/?""")

        fun of(host: String, port: Int): ServerAddress? {
            val isIpv4 = ipv4Regex.matchEntire(host)?.groupValues?.drop(1)?.all { it.toInt() <= 0xff } == true
            return ServerAddress(host, port).takeIf { isIpv4 && port in 1..MAX_PORT }
        }

        /**
         * @return null if [url] is not an http or https url with an IPv4 address.
         */
        fun fromUrl(url: String): ServerAddress? {
            val uri = tryOrNull { URI(url) } ?: return null
            val defaultPort = when (uri.scheme?.lowercase()) {
                "http" -> DEFAULT_HTTP_PORT
                "https" -> DEFAULT_HTTPS_PORT
                else -> return null
            }
            return of(host = uri.host ?: return null, port = if (uri.port == -1) defaultPort else uri.port)
        }

        /**
         * @param homeserver what the user entered to sign in: a url, or an address with its port.
         * @return null if it has no IPv4 address.
         */
        fun fromUserInput(homeserver: String): ServerAddress? {
            val input = homeserver.trim()
            if ("://" in input) return fromUrl(input)
            val (host, port) = hostAndPortRegex.matchEntire(input)?.destructured ?: return null
            return of(host, port.toInt())
        }
    }
}
