/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.localserver.test

import io.element.android.features.localserver.api.LocalService
import io.element.android.features.localserver.api.LocalServiceBrowser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeLocalServiceBrowser(
    val services: MutableStateFlow<List<LocalService>> = MutableStateFlow(emptyList()),
) : LocalServiceBrowser {
    val browsedTypes = mutableListOf<String>()

    override fun browse(serviceType: String): Flow<List<LocalService>> {
        browsedTypes.add(serviceType)
        return services
    }
}
