package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.ChatUi
import com.paulo.elumem.chat.Conn
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.screens.CodeInput
import com.paulo.elumem.ui.screens.CodeOutput
import com.paulo.elumem.ui.screens.markState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UiLogicTest {
    @get:Rule val rule = createComposeRule()

    @Test fun codeFieldKeepsEightUpperAlnumAndShowsTheDash() {
        val state = TextFieldState()
        rule.setContent {
            BasicTextField(state, Modifier.testTag("code"), inputTransformation = CodeInput, outputTransformation = CodeOutput)
        }
        rule.onNodeWithTag("code").performTextInput("k7p2 9x-qm123")
        rule.runOnIdle { assertEquals("K7P29XQM", state.text.toString()) }
        rule.onNodeWithTag("code").assertTextEquals("K7P2-9XQM")
    }

    @Test fun markFollowsRecordingThenStreamingThenBusy() {
        val idle = ChatUi(connection = Conn.Online, loading = false)
        assertEquals(MarkState.Idle, markState(idle, recording = false))
        assertEquals(MarkState.Thinking, markState(idle.copy(busy = true), recording = false))
        val streaming = idle.copy(busy = true, items = listOf(ChatItem.Streaming(0, "Pelo simulador", "unii")))
        assertEquals(MarkState.Responding, markState(streaming, recording = false))
        val thinkingAloud = idle.copy(busy = true, items = listOf(ChatItem.Streaming(0, "Lembrando", "mind")))
        assertEquals(MarkState.Thinking, markState(thinkingAloud, recording = false))
        assertEquals(MarkState.Listening, markState(streaming, recording = true))
        // the stream ended, and its last part is still being revealed on screen
        assertEquals(MarkState.Responding, markState(idle, recording = false, answering = true))
    }
}
