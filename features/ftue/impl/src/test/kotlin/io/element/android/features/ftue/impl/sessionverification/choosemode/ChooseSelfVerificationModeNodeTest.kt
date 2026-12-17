/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.ftue.impl.sessionverification.choosemode

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.bumble.appyx.core.modality.BuildContext
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.architecture.AsyncData
import io.element.android.tests.testutils.lambda.lambdaError
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class ChooseSelfVerificationModeNodeTest : RobolectricTest() {
    private val state = mutableStateOf(aChooseSelfVerificationModeState(AsyncData.Loading()))
    private var resetCount = 0

    @Test
    fun `the reset is opened once when there is nothing to confirm the identity with`() = runAndroidComposeUiTest<ComponentActivity> {
        setNode()
        setButtons(canUseAnotherDevice = false, canUseRecoveryKey = false)
        assertThat(resetCount).isEqualTo(1)
        // The same answer is given again every few seconds.
        setButtons(canUseAnotherDevice = false, canUseRecoveryKey = false)
        assertThat(resetCount).isEqualTo(1)
    }

    @Test
    fun `the reset is not opened while the options are loading`() = runAndroidComposeUiTest<ComponentActivity> {
        setNode()
        waitForIdle()
        assertThat(resetCount).isEqualTo(0)
    }

    @Test
    fun `the reset is not opened when the options could not be loaded`() = runAndroidComposeUiTest<ComponentActivity> {
        setNode()
        state.value = aChooseSelfVerificationModeState(AsyncData.Failure(IllegalStateException("Failed")))
        waitForIdle()
        assertThat(resetCount).isEqualTo(0)
    }

    @Test
    fun `the reset is not opened when another device can be used`() = runAndroidComposeUiTest<ComponentActivity> {
        setNode()
        setButtons(canUseAnotherDevice = true, canUseRecoveryKey = false)
        assertThat(resetCount).isEqualTo(0)
    }

    @Test
    fun `the reset is not opened when the recovery key can be used`() = runAndroidComposeUiTest<ComponentActivity> {
        setNode()
        setButtons(canUseAnotherDevice = false, canUseRecoveryKey = true)
        assertThat(resetCount).isEqualTo(0)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setButtons(canUseAnotherDevice: Boolean, canUseRecoveryKey: Boolean) {
        state.value = aChooseSelfVerificationModeState(AsyncData.Success(aButtonsState(canUseAnotherDevice, canUseRecoveryKey)))
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setNode() {
        val callback = object : ChooseSelfVerificationModeNode.Callback {
            override fun navigateToUseAnotherDevice() = lambdaError()
            override fun navigateToUseRecoveryKey() = lambdaError()
            override fun navigateToResetKey() {
                resetCount++
            }

            override fun navigateToLearnMoreAboutEncryption() = lambdaError()
            override fun onSignOut() = lambdaError()
        }
        val node = ChooseSelfVerificationModeNode(
            buildContext = BuildContext.root(null),
            plugins = listOf(callback),
            presenter = { state.value },
        )
        setContent { node.View(Modifier) }
    }
}
