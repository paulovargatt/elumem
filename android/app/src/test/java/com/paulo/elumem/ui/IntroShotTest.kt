package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.ChatUi
import com.paulo.elumem.chat.Conn
import com.paulo.elumem.chat.Md
import com.paulo.elumem.data.Account
import com.paulo.elumem.ui.screens.ConversationActions
import com.paulo.elumem.ui.screens.ConversationScreen
import com.paulo.elumem.ui.screens.Greet
import com.paulo.elumem.ui.screens.IntroOverlay
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.LumenMode
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The welcome story, each step at its final frame (the marks frozen), light and dark, without a name and with a large
 * font; and the chat it hands over to, the short hello said and the microphone beckoning. Written to build/shots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class IntroShotTest {
    @get:Rule val rule = createComposeRule()

    @After fun light() = LumenMode.force(false)

    private val paulo = Account("1", "paulo", "Paulo Souza", false)
    // a Tuesday morning: the staged offer proposes today at 18:00 and tomorrow at 9:00
    private val now = LocalDateTime.of(2026, 12, 8, 10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Composable
    private fun phone(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) { content() }
    }

    private fun shot(name: String, step: Int, account: Account = paulo, dark: Boolean = false) {
        LumenMode.force(dark)
        rule.shoot(name) { phone { IntroOverlay(account, true, IntroAnchors(), onDone = {}, now = now, initialStep = step) } }
    }

    @Test fun ola() = shot("B-Boas-vindas-1", 0)
    @Test fun pendencias() = shot("B-Boas-vindas-2", 1)
    @Test fun noite() = shot("B-Boas-vindas-3", 2)
    @Test fun convite() = shot("B-Boas-vindas-4", 3)

    @Test fun olaEscuro() = shot("N-Boas-vindas-1", 0, dark = true)
    @Test fun pendenciasEscuro() = shot("N-Boas-vindas-2", 1, dark = true)
    @Test fun noiteEscuro() = shot("N-Boas-vindas-3", 2, dark = true)
    @Test fun conviteEscuro() = shot("N-Boas-vindas-4", 3, dark = true)

    @Test fun semNome() = shot("B-Boas-vindas-1-sem-nome", 0, account = Account("2", "bia", "bia", false))

    @Test fun fonteGrande() = big("B-Boas-vindas-fonte-grande", 3)

    // the longest line: whole, never cut, the stage smaller for it
    @Test fun fonteGrandePendencias() = big("B-Boas-vindas-2-fonte-grande", 1)

    // a phone narrower than the stage: the bubble keeps inside what it shows
    @Config(qualifiers = "w360dp-h740dp-xhdpi")
    @Test fun estreito() = shot("B-Boas-vindas-2-estreito", 1)

    private fun big(name: String, step: Int) = rule.shoot(name) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, 2f)) {
            phone { IntroOverlay(paulo, true, IntroAnchors(), onDone = {}, now = now, initialStep = step) }
        }
    }

    @Test fun primeiraConversa() = rule.shoot("B-Conversa-primeira") {
        val hello = "Olá, Paulo! Eu sou o **Elumem**. Tudo o que você me contar fica guardado nesta conversa, que nunca termina, " +
            "e eu lembro quando você precisar.\n\nPara começar, quero te conhecer: o que anda ocupando a sua cabeça esses dias? " +
            "Pode responder por voz, do seu jeito."
        val today = LocalDate.of(2026, 12, 8)
        val ui = ChatUi(
            connection = Conn.Online, loading = false,
            items = listOf(ChatItem.Day("Hoje", today), ChatItem.Assistant(1, Md.parse(hello), now, hello)),
        )
        phone { ConversationScreen(ui, object : ConversationActions {}, today = today, greet = Greet(beckon = true, focus = false)) }
    }
}
