/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.login.impl.localserver

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.login.impl.R
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnceWithParam
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class LocalServersViewTest : RobolectricTest() {
    @Test
    fun `clicking on a server invokes the callback, and its address is displayed`() = runAndroidComposeUiTest {
        val server = aLocalServer(name = "Office", address = "192.168.1.57:8008", health = LocalServerHealth.Reachable(12))
        ensureCalledOnceWithParam(server) { callback ->
            setLocalServersView(aLocalServersState(content = aLocalServersContentFound(server)), onServerClick = callback)
            onNodeWithText("192.168.1.57:8008", useUnmergedTree = true).assertIsDisplayed()
            onNodeWithText("Ready (12 ms)", useUnmergedTree = true).assertIsDisplayed()
            onNodeWithText("Office").performClick()
        }
    }

    @Test
    fun `clicking on a server does nothing while signing in`() = runAndroidComposeUiTest {
        setLocalServersView(aLocalServersState(content = aLocalServersContentFound(aLocalServer(name = "Office"))), enabled = false)
        onNodeWithText("Office").performClick()
    }

    @Test
    fun `a server which appears while another one is pressed is not chosen`() = runAndroidComposeUiTest<ComponentActivity> {
        val clicked = mutableListOf<String>()
        val office = aLocalServer(name = "Office", address = "192.168.1.57:8008")
        val annex = aLocalServer(name = "Annex", address = "192.168.1.9:8008")
        var content by mutableStateOf(aLocalServersContentFound(office))
        setContent {
            LocalServersView(
                state = aLocalServersState(content = content),
                enabled = true,
                onServerClick = { clicked.add(it.name) },
            )
        }
        onNodeWithText("Office").performTouchInput { down(center) }
        // The servers are sorted, so this one takes the place under the finger
        content = aLocalServersContentFound(annex, office)
        waitForIdle()
        onNodeWithText("Annex").assertIsDisplayed()
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertThat(clicked).doesNotContain("Annex")
    }

    @Test
    fun `clicking on search emits the expected event`() = runAndroidComposeUiTest {
        val eventSink = EventsRecorder<LocalServersEvent>()
        setLocalServersView(aLocalServersState(content = LocalServersContent.SearchOnDemand, eventSink = eventSink))
        clickOn(R.string.screen_change_server_local_servers_action_search)
        eventSink.assertSingle(LocalServersEvent.Search)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setLocalServersView(
        state: LocalServersState,
        enabled: Boolean = true,
        onServerClick: (LocalServer) -> Unit = EnsureNeverCalledWithParam(),
    ) {
        setContent {
            LocalServersView(state = state, enabled = enabled, onServerClick = onServerClick)
        }
    }
}
