/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration
import kotlin.time.measureTimedValue

interface MatrixServerProbe {
    /**
     * Ask the server at [host]:[port] for the Matrix versions it supports.
     * @return how long it took to answer, or null if it does not answer like a Matrix server.
     */
    suspend fun probe(host: String, port: Int): Duration?
}

/**
 * Uses a plain socket because the network security config only lets http clients use clear text with a fixed list of domains, not with the
 * ip address of a local server. No user data is sent.
 */
@ContributesBinding(AppScope::class)
class DefaultMatrixServerProbe(
    private val coroutineDispatchers: CoroutineDispatchers,
) : MatrixServerProbe {
    override suspend fun probe(host: String, port: Int): Duration? = withContext(coroutineDispatchers.io) {
        try {
            val (isMatrixServer, duration) = measureTimedValue { readStatus(host, port) == STATUS_OK }
            duration.takeIf { isMatrixServer }
        } catch (e: IOException) {
            Timber.d(e, "The local server does not answer")
            null
        }
    }

    private fun readStatus(host: String, port: Int): String = Socket().use { socket ->
        socket.connect(InetSocketAddress(host, port), TIMEOUT_MILLIS)
        socket.soTimeout = TIMEOUT_MILLIS
        val request = "GET /_matrix/client/versions HTTP/1.1\r\nHost: $host:$port\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().write(request.toByteArray())
        // Never read more than the status, the other side is not trusted
        val status = ByteArray(STATUS_OK.length)
        DataInputStream(socket.getInputStream()).readFully(status)
        status.toString(Charsets.US_ASCII)
    }

    private companion object {
        const val STATUS_OK = "HTTP/1.1 200"
        const val TIMEOUT_MILLIS = 2_000
    }
}
