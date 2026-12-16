/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.call.impl.services.ElementCallForegroundService
import io.element.android.features.call.test.FakeCurrentCallTracker
import io.element.android.features.call.test.FakeRingingCallTracker
import io.element.android.features.callnative.impl.analytics.ElementXCallAnalytics
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.test.FakeMatrixClientProvider
import io.element.android.libraries.preferences.test.InMemoryAppPreferencesStore
import io.element.android.services.analytics.test.FakeAnalyticsService
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Screen sharing needs the option and the manifest entries together: with the option alone the share
 * button appears, and the first share is refused by the system.
 */
class ScreenSharingTest : RobolectricTest() {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun `calls are built with screen sharing turned on`() = runTest {
        assertThat(createControllers().options().isScreenSharingEnabled).isTrue()
    }

    @Test
    fun `the call service declares the screen capture type next to the library's own`() {
        val service = context.packageManager.getServiceInfo(
            ComponentName(context, ElementCallForegroundService::class.java),
            0,
        )

        assertThat(service.foregroundServiceType).isEqualTo(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
        assertThat(service.exported).isFalse()
    }

    @Test
    fun `the app requests the permission a screen capture service needs`() {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)

        assertThat(packageInfo.requestedPermissions.orEmpty().toList())
            .contains(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION)
    }

    @Test
    fun `native calls are on by default, as the WebView call cannot share the screen`() = runTest {
        assertThat(FakeFeatureFlagService().isFeatureEnabled(FeatureFlags.NativeCall)).isTrue()
    }

    private fun TestScope.createControllers() = DefaultElementCallControllers(
        context = context,
        matrixClientProvider = FakeMatrixClientProvider(),
        backendFactory = { error("The options are read without building a call stack") },
        currentCallTracker = FakeCurrentCallTracker(),
        ringingCallTracker = FakeRingingCallTracker(),
        appForegroundStateService = FakeAppForegroundStateService(),
        appPreferencesStore = InMemoryAppPreferencesStore(),
        featureFlagService = FakeFeatureFlagService(),
        analytics = ElementXCallAnalytics(
            appCoroutineScope = backgroundScope,
            analyticsService = FakeAnalyticsService(),
            clientFactories = emptySet(),
        ),
    )
}
