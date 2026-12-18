/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.network

import io.element.android.libraries.matrix.impl.fixtures.fakes.FakeFfiHttpCertificate
import org.matrix.rustcomponents.sdk.HttpCertificate

class FakeHttpCertificateProvider : HttpCertificateProvider {
    override fun provide(der: ByteArray): HttpCertificate = FakeFfiHttpCertificate(der)
}
