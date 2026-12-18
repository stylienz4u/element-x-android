/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.network

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import org.matrix.rustcomponents.sdk.HttpCertificate

interface HttpCertificateProvider {
    /**
     * @param der a certificate, DER encoded.
     */
    fun provide(der: ByteArray): HttpCertificate
}

@ContributesBinding(AppScope::class)
class RustHttpCertificateProvider : HttpCertificateProvider {
    override fun provide(der: ByteArray): HttpCertificate = HttpCertificate.fromBytes(der)
}
