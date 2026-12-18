/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.impl

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

internal fun aKeyPair(curve: String = "secp256r1"): KeyPair {
    return KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(curve)) }.generateKeyPair()
}

/**
 * A certificate like the one a server makes for itself, DER encoded.
 * @param of whose public key it has.
 * @param signedBy who made it: [of] itself for a real one.
 */
internal fun aCertificate(of: KeyPair, signedBy: KeyPair = of): ByteArray {
    val algorithm = der(SEQUENCE, der(OBJECT_ID, ecdsaWithSha256))
    val issuerAndSubject = der(SEQUENCE, der(SET, der(SEQUENCE, der(OBJECT_ID, commonName), der(UTF8_STRING, "Chat Server".toByteArray()))))
    val validity = der(SEQUENCE, der(UTC_TIME, "200101000000Z".toByteArray()), der(UTC_TIME, "491231000000Z".toByteArray()))
    val serialNumber = der(INTEGER, byteArrayOf(1))
    val content = der(SEQUENCE, serialNumber, algorithm, issuerAndSubject, validity, issuerAndSubject, of.public.encoded)
    val signature = Signature.getInstance("SHA256withECDSA").run {
        initSign(signedBy.private)
        update(content)
        sign()
    }
    return der(SEQUENCE, content, algorithm, der(BIT_STRING, byteArrayOf(0) + signature))
}

private const val INTEGER = 0x02
private const val BIT_STRING = 0x03
private const val OBJECT_ID = 0x06
private const val UTF8_STRING = 0x0c
private const val UTC_TIME = 0x17
private const val SEQUENCE = 0x30
private const val SET = 0x31
private val ecdsaWithSha256 = byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x04, 0x03, 0x02)
private val commonName = byteArrayOf(0x55, 0x04, 0x03)

private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
    val content = parts.fold(ByteArray(0)) { all, part -> all + part }
    val length = when {
        content.size < 0x80 -> byteArrayOf(content.size.toByte())
        content.size < 0x100 -> byteArrayOf(0x81.toByte(), content.size.toByte())
        else -> byteArrayOf(0x82.toByte(), (content.size shr 8).toByte(), content.size.toByte())
    }
    return byteArrayOf(tag.toByte()) + length + content
}
