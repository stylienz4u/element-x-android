/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Who a server is. Only the server has the private key which belongs to [publicKey], so nobody else on the network can pretend to be it.
 * @property serverName The domain of its user ids.
 * @property publicKey The public key, X.509 and base64 encoded.
 */
data class ServerIdentity(
    val serverName: String,
    val publicKey: String,
)

/**
 * What a server has proven.
 * @property identity Who it is.
 * @property certificate The only root certificate, DER encoded, to accept for an encrypted connection to this server. It is not part of who
 * the server is: a server makes another one, for the same key, each time it starts.
 */
class ServerProof(
    val identity: ServerIdentity,
    val certificate: ByteArray,
)

interface ServerIdentityProbe {
    /**
     * Ask the server at [address] to prove who it is. Nothing about the user is sent.
     * @return null if nothing answers, or if the proof is not valid.
     */
    suspend fun probe(address: ServerAddress): ServerProof?
}

/**
 * The server signs a random value chosen here, so an old answer is useless, and the address it was reached at, so another device can not
 * forward the question to the real server and then receive what is sent to it.
 *
 * The answer is not encrypted, and it does not need to be: it comes with the certificate for the encrypted connections, which is only
 * accepted when it is made with the key of the server. Somebody who changes the answer on its way gets a certificate which is refused, or one
 * which only the server can use.
 *
 * Uses a plain socket because the network security config only lets http clients use clear text with a fixed list of domains, not with the
 * ip address of a local server.
 */
@ContributesBinding(AppScope::class)
class DefaultServerIdentityProbe(
    private val coroutineDispatchers: CoroutineDispatchers,
) : ServerIdentityProbe {
    @Serializable
    private data class Answer(
        @SerialName("server_name") val serverName: String,
        @SerialName("address") val address: String,
        @SerialName("nonce") val nonce: String,
        @SerialName("public_key") val publicKey: String,
        @SerialName("signature") val signature: String,
        @SerialName("certificate") val certificate: String,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

    override suspend fun probe(address: ServerAddress): ServerProof? = withContext(coroutineDispatchers.io) {
        try {
            val nonce = createNonce()
            ask(address, nonce)
                ?.let { json.decodeFromString<Answer>(it) }
                ?.toProof(address, nonce)
        } catch (e: IOException) {
            Timber.d("No server identity at $address: ${e.message}")
            null
        } catch (e: SerializationException) {
            // Do not log the message, it contains the answer
            Timber.d("Unexpected server identity at $address: ${e.javaClass.simpleName}")
            null
        } catch (e: IllegalArgumentException) {
            Timber.d("Unexpected encoding of the server identity at $address: ${e.javaClass.simpleName}")
            null
        } catch (e: GeneralSecurityException) {
            Timber.w("Invalid proof of the server identity at $address: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun createNonce(): String {
        val bytes = ByteArray(NONCE_SIZE).also { secureRandom.nextBytes(it) }
        return Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(bytes)
    }

    /**
     * @return the body of the answer, or null if the server does not know this question.
     */
    private fun ask(address: ServerAddress, nonce: String): String? = Socket().use { socket ->
        val deadline = TimeSource.Monotonic.markNow() + TIMEOUT
        fun remainingMillis() = -deadline.elapsedNow().inWholeMilliseconds.toInt()
        socket.connect(InetSocketAddress(address.host, address.port), remainingMillis())
        // With HTTP 1.0 the answer is never sent in chunks, and it ends when the connection is closed
        val request = "GET $PATH?nonce=$nonce HTTP/1.0\r\nHost: $address\r\nAccept: application/json\r\n\r\n"
        socket.getOutputStream().write(request.toByteArray())
        // The other side is not trusted: limit both the size of the answer and the time it takes
        val answer = ByteArray(MAX_ANSWER_SIZE)
        var size = 0
        while (size < answer.size) {
            socket.soTimeout = remainingMillis().coerceAtLeast(0).takeIf { it > 0 } ?: throw IOException("The answer takes too long")
            val count = socket.getInputStream().read(answer, size, answer.size - size)
            if (count == -1) break
            size += count
        }
        val (headers, body) = String(answer, 0, size, Charsets.UTF_8).split("\r\n\r\n", limit = 2).takeIf { it.size == 2 } ?: return null
        body.takeIf { statusOkRegex.containsMatchIn(headers) }
    }

    /**
     * @return null if the answer does not prove who the server is.
     */
    private fun Answer.toProof(expectedAddress: ServerAddress, expectedNonce: String): ServerProof? {
        if (nonce != expectedNonce || address != expectedAddress.toString()) return null
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(publicKey))) as ECPublicKey
        if (key.params.order.bitLength() != KEY_SIZE_BITS) return null
        val isSigned = Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update("$SIGNATURE_CONTEXT\n$serverName\n$address\n$nonce".toByteArray())
            verify(Base64.decode(signature))
        }
        if (!isSigned) return null
        val rootCertificate = CertificateFactory.getInstance("X.509").generateCertificate(Base64.decode(certificate).inputStream()) as X509Certificate
        // The certificate is not signed with the rest of the answer. It is the one of the server only if it has the key which has just been
        // proven, and then nobody else can make a connection which it accepts.
        if (!rootCertificate.publicKey.encoded.contentEquals(key.encoded)) return null
        // Throws if it was not made with this key
        rootCertificate.verify(key)
        return ServerProof(
            identity = ServerIdentity(serverName = serverName, publicKey = publicKey),
            certificate = rootCertificate.encoded,
        )
    }

    private companion object {
        const val PATH = "/_chat_server/v1/identity"
        const val SIGNATURE_CONTEXT = "chat-server-identity-v1"
        const val NONCE_SIZE = 32
        const val KEY_SIZE_BITS = 256
        const val MAX_ANSWER_SIZE = 8 * 1024
        val TIMEOUT = 3.seconds
        val statusOkRegex = Regex("""^HTTP/1\.[01] 200\b""")
    }
}
