/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class DefaultServerIdentityProbeTest {
    private val keyPair = aKeyPair()
    private val certificate = aCertificate(of = keyPair)

    @Test
    fun `probe - a server which proves who it is`() {
        var request = emptyList<String>()
        val proof = probe { address, nonce, lines ->
            request = lines
            answer(proof(address, nonce))
        }
        assertThat(proof?.identity).isEqualTo(ServerIdentity(serverName = "chat.internal", publicKey = keyPair.encodedPublicKey()))
        assertThat(proof?.certificate).isEqualTo(certificate)
        assertThat(request.first()).matches("GET /_chat_server/v1/identity\\?nonce=[A-Za-z0-9_-]{43} HTTP/1.0")
        assertThat(request.drop(1).map { it.substringBefore(":") }).containsExactly("Host", "Accept")
    }

    @Test
    fun `probe - each question is different`() {
        val nonces = mutableSetOf<String>()
        repeat(3) {
            probe { address, nonce, _ ->
                nonces.add(nonce)
                answer(proof(address, nonce))
            }
        }
        assertThat(nonces).hasSize(3)
    }

    @Test
    fun `probe - another device which copies the public key has no valid signature`() {
        val attacker = aKeyPair()
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, signedBy = attacker)) }).isNull()
    }

    @Test
    fun `probe - the certificate of another device is refused`() {
        val attacker = aKeyPair()
        // Somebody on the way changes the certificate, to read the password which is sent later
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, certificate = aCertificate(of = attacker))) }).isNull()
    }

    @Test
    fun `probe - a certificate with the key of the server which the server did not make is refused`() {
        val forged = aCertificate(of = keyPair, signedBy = aKeyPair())
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, certificate = forged)) }).isNull()
    }

    @Test
    fun `probe - a certificate which the server made for another key is refused`() {
        // Like the ones which the server shows on each connection, and which anybody can copy
        val copied = aCertificate(of = aKeyPair(), signedBy = keyPair)
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, certificate = copied)) }).isNull()
    }

    @Test
    fun `probe - an answer without certificate is refused`() {
        val identity = probe { address, nonce, _ ->
            answer(proof(address, nonce)).replace(Regex(""","certificate":"[^"]*""""), "").also { check("certificate" !in it) }
        }
        assertThat(identity).isNull()
    }

    @Test
    fun `probe - only the certificate is kept`() {
        val proof = probe { address, nonce, _ -> answer(proof(address, nonce, certificate = certificate + byteArrayOf(1, 2, 3))) }
        assertThat(proof?.certificate).isEqualTo(certificate)
    }

    @Test
    fun `probe - an old answer is refused`() {
        val oldNonce = "A".repeat(43)
        assertThat(probe { address, _, _ -> answer(proof(address, oldNonce)) }).isNull()
        // Even when it pretends to be for this question
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, signedNonce = oldNonce)) }).isNull()
    }

    @Test
    fun `probe - an answer forwarded from the real server is refused`() {
        assertThat(probe { _, nonce, _ -> answer(proof("192.168.1.5:8008", nonce)) }).isNull()
        // Even when the address is changed on the way
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, signedAddress = "192.168.1.5:8008")) }).isNull()
    }

    @Test
    fun `probe - the name of the server is signed too`() {
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, signedServerName = "other.internal")) }).isNull()
    }

    @Test
    fun `probe - other types of keys are refused`() {
        listOf(
            aKeyPair("secp384r1"),
            KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair(),
        ).forEach { otherKeyPair ->
            assertThat(probe { address, nonce, _ -> answer(proof(address, nonce, keyPair = otherKeyPair)) }).isNull()
        }
    }

    @Test
    fun `probe - unexpected answers are refused`() {
        listOf(
            "",
            "HTTP/1.1 404 Not Found\r\n\r\n{}",
            "HTTP/1.1 200 OK",
            "HTTP/1.1 200 OK\r\n\r\n",
            "HTTP/1.1 200 OK\r\n\r\n<html>Router login</html>",
            "HTTP/1.1 200 OK\r\n\r\n{}",
            "HTTP/1.1 200 OK\r\n\r\n[1,2,3]",
            "SSH-2.0-OpenSSH_9.9\r\n",
        ).forEach { answer ->
            assertThat(probe { _, _, _ -> answer }).isNull()
        }
    }

    @Test
    fun `probe - a status which is not OK is refused even with a valid proof`() {
        assertThat(probe { address, nonce, _ -> answer(proof(address, nonce)).replace("200 OK", "500 Error") }).isNull()
    }

    @Test
    fun `probe - invalid encodings are refused`() {
        listOf(
            "publicKey" to "***",
            "publicKey" to "AAAA",
            "signature" to "***",
            "signature" to "AAAA",
            "signature" to "",
            "certificate" to "***",
            "certificate" to "AAAA",
            "certificate" to "",
        ).forEach { (field, value) ->
            val identity = probe { address, nonce, _ ->
                val proof = proof(address, nonce)
                answer(
                    when (field) {
                        "signature" -> proof.copy(signature = value)
                        "certificate" -> proof.copy(certificate = value)
                        else -> proof.copy(publicKey = value)
                    }
                )
            }
            assertThat(identity).isNull()
        }
    }

    @Test
    fun `probe - an endless answer is cut`() {
        val (identity, duration) = measureTimedValue {
            probeWithSocket { socket ->
                val chunk = "HTTP/1.1 200 OK\r\nX: ${"a".repeat(1_000)}\r\n".toByteArray()
                ignoreClosed { while (true) socket.getOutputStream().write(chunk) }
            }
        }
        assertThat(identity).isNull()
        assertThat(duration).isLessThan(10.seconds)
    }

    @Test
    fun `probe - a server which answers one byte at a time does not block`() {
        val (identity, duration) = measureTimedValue {
            probeWithSocket { socket ->
                ignoreClosed {
                    repeat(100) {
                        socket.getOutputStream().write('H'.code)
                        Thread.sleep(200)
                    }
                }
            }
        }
        assertThat(identity).isNull()
        assertThat(duration).isLessThan(10.seconds)
    }

    @Test
    fun `probe - nothing listens`() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        assertThat(probe(port)).isNull()
    }

    private data class Proof(
        val serverName: String,
        val address: String,
        val nonce: String,
        val publicKey: String,
        val signature: String,
        val certificate: String,
    )

    private fun proof(
        address: String,
        nonce: String,
        keyPair: KeyPair = this.keyPair,
        signedBy: KeyPair = keyPair,
        signedServerName: String = "chat.internal",
        signedAddress: String = address,
        signedNonce: String = nonce,
        certificate: ByteArray = this.certificate,
    ): Proof {
        val algorithm = if (signedBy.private.algorithm == "RSA") "SHA256withRSA" else "SHA256withECDSA"
        val signature = Signature.getInstance(algorithm).run {
            initSign(signedBy.private)
            update("chat-server-identity-v1\n$signedServerName\n$signedAddress\n$signedNonce".toByteArray())
            sign()
        }
        return Proof(
            serverName = "chat.internal",
            address = address,
            nonce = nonce,
            publicKey = keyPair.encodedPublicKey(),
            signature = Base64.getEncoder().encodeToString(signature),
            certificate = Base64.getEncoder().encodeToString(certificate),
        )
    }

    private fun answer(proof: Proof) = "HTTP/1.0 200 OK\r\nContent-Type: application/json\r\n\r\n" + with(proof) {
        """{"name":"Office","server_name":"$serverName","address":"$address","nonce":"$nonce","public_key":"$publicKey",""" +
            """"signature":"$signature","certificate":"$certificate"}"""
    }

    private fun probe(answer: (address: String, nonce: String, request: List<String>) -> String): ServerProof? = probeWithSocket { socket ->
        val request = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
        val nonce = request.first().substringAfter("nonce=").substringBefore(" ")
        socket.getOutputStream().write(answer("127.0.0.1:${socket.localPort}", nonce, request).toByteArray())
    }

    private fun probeWithSocket(onConnection: (Socket) -> Unit): ServerProof? {
        return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) { server.accept().use(onConnection) }
            probe(server.localPort)
        }
    }

    private fun probe(port: Int): ServerProof? = runBlocking {
        DefaultServerIdentityProbe(realDispatchers).probe(ServerAddress("127.0.0.1", port))
    }

    private fun ignoreClosed(block: () -> Unit) = try {
        block()
    } catch (_: SocketException) {
        // Expected, the probe gave up
    }

    private fun KeyPair.encodedPublicKey() = Base64.getEncoder().encodeToString(public.encoded)
}
