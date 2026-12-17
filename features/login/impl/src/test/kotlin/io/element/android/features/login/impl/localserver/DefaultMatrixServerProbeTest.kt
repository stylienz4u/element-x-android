/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.localserver

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class DefaultMatrixServerProbeTest {
    @Test
    fun `probe - a server which supports Matrix is reachable`() {
        var request = ""
        val isReachable = probe { socket ->
            request = socket.getInputStream().bufferedReader().readLine()
            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}".toByteArray())
        }
        assertThat(isReachable).isTrue()
        assertThat(request).isEqualTo("GET /_matrix/client/versions HTTP/1.1")
    }

    @Test
    fun `probe - a server which is not ready is not reachable`() {
        assertThat(probe { it.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray()) }).isFalse()
    }

    @Test
    fun `probe - something else than an http server is not reachable`() {
        assertThat(probe { it.getOutputStream().write("SSH-2.0-OpenSSH_9.9\r\n".toByteArray()) }).isFalse()
    }

    @Test
    fun `probe - a server which closes the connection is not reachable`() {
        assertThat(probe { }).isFalse()
    }

    @Test
    fun `probe - a server which never answers is not reachable`() {
        assertThat(probe { Thread.sleep(4_000) }).isFalse()
    }

    @Test
    fun `probe - a closed port is not reachable`() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        assertThat(probe(port)).isFalse()
    }

    private fun probe(onConnection: (Socket) -> Unit): Boolean {
        return ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) { server.accept().use(onConnection) }
            probe(server.localPort)
        }
    }

    private fun probe(port: Int): Boolean = runBlocking {
        val dispatchers = CoroutineDispatchers(io = Dispatchers.IO, computation = Dispatchers.Default, main = Dispatchers.Default)
        DefaultMatrixServerProbe(dispatchers).probe(InetAddress.getLoopbackAddress().hostAddress.orEmpty(), port) != null
    }
}
