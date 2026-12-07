package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.paulo.elumem.capture.RecIssue
import com.paulo.elumem.capture.RecState
import com.paulo.elumem.capture.RecStatus
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.ChatUi
import com.paulo.elumem.chat.Conn
import com.paulo.elumem.chat.Md
import com.paulo.elumem.chat.MemoryBlock
import com.paulo.elumem.chat.MemoryGroup
import com.paulo.elumem.chat.MemoryUi
import com.paulo.elumem.data.Account
import com.paulo.elumem.data.AppInfo
import com.paulo.elumem.data.PendingItem
import com.paulo.elumem.data.Redeem
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.data.VoiceProgress
import com.paulo.elumem.ui.screens.ConversationActions
import com.paulo.elumem.ui.screens.ConversationScreen
import com.paulo.elumem.ui.screens.MemoryActions
import com.paulo.elumem.ui.screens.MemoryScreen
import com.paulo.elumem.ui.screens.RecordingActions
import com.paulo.elumem.ui.screens.RecordingScreen
import com.paulo.elumem.ui.screens.SettingsActions
import com.paulo.elumem.ui.screens.SettingsContent
import com.paulo.elumem.ui.screens.SignInScreen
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
 * Screens with the B mockups' data, rendered on the JVM (Robolectric native graphics) to build/shots:
 * compare with scratchpad/render/B-*.png. The 40 dp band on top stands in for the status bar.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ScreenShotTest {
    @get:Rule val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 6)
    private fun at(day: Int, h: Int, m: Int, month: Int = 12) =
        LocalDateTime.of(2026, month, day, h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Composable
    private fun phone(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) { content() }
    }

    private val chat = ChatUi(
        connection = Conn.Online,
        busy = true,
        loading = false,
        items = listOf(
            ChatItem.Summary(6251, 4, "Bruna aceitou a vaga de atendimento", at(2, 18, 2), open = false),
            ChatItem.Summary(6255, 2, "Link salvo: tabela de comissões", at(3, 11, 40), open = false),
            ChatItem.Day("Hoje", today),
            ChatItem.Voice(
                6257, 252_000,
                "Saí agora do café com o Rafael. Ele topa entrar com 30% da loja de Pinheiros, mas antes quer ver o DRE dos últimos seis meses e…",
                at(6, 10, 24),
            ),
            ChatItem.Assistant(
                6258,
                Md.parse(
                    "Guardei a conversa com o Rafael. Ficou assim:\n\n- **Sociedade:** 30% do investimento da loja nova.\n" +
                        "- **Condição:** ver o DRE dos últimos 6 meses.\n- **Prazo:** sua resposta até sexta, dia 11.",
                ),
                at(6, 10, 25),
            ),
            ChatItem.User(6259, "Quanto sai hoje o frete de 40 caixas pra Curitiba?", emptyList(), at(6, 10, 31)),
            ChatItem.Thought("Lembrando o envio de outubro: caixas de 4 kg.", key = "t1"),
            ChatItem.Tool(6260, "Buscou na web: preço do frete Correios", null),
            ChatItem.Streaming(0, "Pelo simulador dos Correios, o PAC de 40 caixas de 4 kg até Curitiba fica em torno de", "unii"),
        ),
    )

    @Test fun entrar() = rule.shoot("B-Entrar") {
        phone { SignInScreen(initialCode = "K7P29XQM", redeem = { Redeem.Fail("") }) }
    }

    @Test fun entrarError() = rule.shoot("B-Entrar-erro") {
        phone { SignInScreen(initialCode = "K7P2", initialError = "Código não encontrado. Confira e tente de novo.", redeem = { Redeem.Fail("") }) }
    }

    @Test fun conversa() = rule.shoot("B-Conversa") {
        phone { ConversationScreen(chat, object : ConversationActions {}, today = today) }
    }

    @Test fun conversaStates() = rule.shoot("B-Conversa-estados") {
        val ui = chat.copy(
            busy = false,
            items = chat.items.take(6) + listOf(
                ChatItem.Pending(PendingItem("p1", "text", "Me lembra de ligar para a Ipê amanhã às 9h", at(6, 10, 40), null)),
                ChatItem.Pending(PendingItem("p2", "text", "Manda o resumo da semana para a Bruna", at(6, 10, 41), "O servidor recusou esta mensagem.")),
            ),
            connection = Conn.Reconnecting,
        )
        phone {
            ConversationScreen(
                ui, object : ConversationActions {}, today = today,
                app = AppInfo("server", true, 86, false),
                rec = RecState("r1", RecStatus.Recording, 768_000, 0.5f, List(64) { 0.4f }, 12),
                askNotifications = true,
            )
        }
    }

    @Test fun conversaVazia() = rule.shoot("B-Conversa-vazia") {
        phone { ConversationScreen(ChatUi(connection = Conn.Online, loading = false), object : ConversationActions {}, today = today) }
    }

    @Test fun conversaCarregando() = rule.shoot("B-Conversa-carregando") {
        phone { ConversationScreen(ChatUi(connection = Conn.Connecting, loading = true), object : ConversationActions {}, today = today) }
    }

    @Test fun conversaDesatualizada() = rule.shoot("B-Conversa-atualize") {
        phone { ConversationScreen(ChatUi(connection = Conn.Outdated, outdated = "Servidor: protocolo 3"), object : ConversationActions {}) }
    }

    @Test fun gravando() = rule.shoot("B-Gravando", t = 0.9f) {
        phone {
            RecordingScreen(
                RecState("r1", RecStatus.Recording, 768_000, 0.62f, List(64) { i -> 0.35f + 0.6f * ((i * 37) % 11) / 10f }, 12),
                object : RecordingActions {},
                transcript = VoiceProgress(
                    "…se o Rafael entrar com os 30%, a gente abre Pinheiros em março sem empréstimo. A Bruna fica no atendimento da loja nova e",
                    12, null, null,
                ),
            )
        }
    }

    @Test fun gravandoPausado() = rule.shoot("B-Gravando-pausado") {
        phone {
            RecordingScreen(
                RecState("r1", RecStatus.Paused, 252_000, 0f, List(64) { 0f }, 4),
                object : RecordingActions {},
                issue = RecIssue(RecIssue.Kind.Interrupted, "Pausado por uma ligação. Continua sozinho quando ela terminar."),
                transcript = null,
            )
        }
    }

    private fun b(id: Int, n: Int, text: String?, to: Long?, open: Boolean = false, children: List<MemoryBlock> = emptyList()) =
        MemoryBlock(id, n, text, null, to, open, children)

    private val memory = MemoryUi(
        loading = false, connection = Conn.Online, count = 6260,
        groups = listOf(
            MemoryGroup("Hoje", listOf(
                b(6257, 2, VoiceNote.format(252_000, "Rafael topa 30% da loja de Pinheiros"), at(6, 10, 25)),
                b(6259, 2, "Frete de 40 caixas para Curitiba", at(6, 10, 32)),
            )),
            MemoryGroup("Esta semana", listOf(
                b(6255, 2, "Link salvo: tabela de comissões", at(3, 11, 40)),
                b(6251, 4, "Bruna aceitou a vaga de atendimento", at(2, 18, 2)),
                b(6243, 8, "Meta de dezembro: R$ 180 mil", at(30, 9, 0, month = 11)),
            )),
            MemoryGroup("Novembro", listOf(b(6100, 64, "Black Friday: 3 vezes o movimento", at(28, 20, 0, month = 11)))),
            MemoryGroup("Outubro", listOf(b(5900, 64, "Envio de outubro: caixas de 4 kg", at(20, 20, 0, month = 10)))),
            MemoryGroup("Setembro", listOf(b(5700, 64, "Reforma da vitrine", at(20, 20, 0, month = 9)))),
            MemoryGroup("Abril", listOf(b(5300, 64, "Contrato do galpão", at(20, 20, 0, month = 4)))),
            MemoryGroup("Março", listOf(
                b(5120, 8, "Embalagem kraft fechada com a Ipê", at(14, 16, 0, month = 3), open = true, children = listOf(
                    b(5120, 4, "Cotou 3 fornecedores, Ipê ganhou", at(12, 16, 0, month = 3)),
                    b(5124, 4, "R$ 1,42/un acima de 5 mil caixas", at(14, 16, 0, month = 3)),
                )),
                b(5098, 16, "Ideia: kit presente com cartão", at(9, 16, 0, month = 3)),
            )),
        ),
    )

    @Test fun memoria() = rule.shoot("B-Memoria") {
        phone { MemoryScreen(memory, object : MemoryActions {}, today = today) }
    }

    @Test fun memoriaCarregando() = rule.shoot("B-Memoria-carregando") {
        phone { MemoryScreen(MemoryUi(loading = true), object : MemoryActions {}, today = today) }
    }

    @Test fun ajustes() = rule.shoot("B-Ajustes") {
        phone {
            Box(Modifier.fillMaxSize().background(Lumen.Shadow.copy(alpha = .32f)), contentAlignment = Alignment.BottomCenter) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).background(Lumen.Ground).padding(top = 24.dp)) {
                    SettingsContent(
                        Account("7", "ana", "Ana Souza", admin = true), AppInfo("server", true, 64, false), notificationsOn = true,
                        server = "https://elumem.exemplo.com.br", version = "0.1.0", actions = object : SettingsActions {},
                    )
                }
            }
        }
    }

    // the lamp's dark mode: the same screens on "B · Noite" (LumenMode is global, so every test puts it back)
    @After fun light() = LumenMode.force(false)

    private fun night(name: String, t: Float = 1.3f, content: @Composable () -> Unit) {
        LumenMode.force(true)
        rule.shoot(name, t, content)
    }

    @Test fun conversaEscura() = night("N-Conversa") {
        phone { ConversationScreen(chat, object : ConversationActions {}, today = today) }
    }

    @Test fun conversaEstadosEscura() = night("N-Conversa-estados") {
        val ui = chat.copy(
            busy = false,
            items = chat.items.take(6) + listOf(
                ChatItem.Pending(PendingItem("p1", "text", "Me lembra de ligar para a Ipê amanhã às 9h", at(6, 10, 40), null)),
                ChatItem.Pending(PendingItem("p2", "text", "Manda o resumo da semana para a Bruna", at(6, 10, 41), "O servidor recusou esta mensagem.")),
            ),
        )
        phone { ConversationScreen(ui, object : ConversationActions {}, today = today, app = AppInfo("server", true, 86, false), askNotifications = true) }
    }

    @Test fun conversaCodigoEscura() = night("N-Conversa-codigo") {
        val ui = chat.copy(
            busy = false,
            items = listOf(
                ChatItem.Day("Hoje", today),
                ChatItem.User(1, "Como ficou a tabela de comissões?", emptyList(), at(6, 9, 0)),
                ChatItem.Assistant(
                    2,
                    Md.parse(
                        "## Comissões de dezembro\n\nA regra nova vale a partir do dia 1º. Em resumo:\n\n" +
                            "| Faixa | Comissão |\n| --- | --- |\n| até R\$ 50 mil | 3% |\n| acima | 4,5% |\n\n" +
                            "> A Bruna entra na faixa de cima a partir de janeiro.\n\n" +
                            "```\ncomissao = venda * (venda > 50000 ? 0.045 : 0.03)\n```\n\n1. Conferir o DRE\n2. Avisar a equipe",
                    ),
                    at(6, 9, 1),
                ),
            ),
        )
        phone { ConversationScreen(ui, object : ConversationActions {}, today = today) }
    }

    @Test fun entrarEscuro() = night("N-Entrar") {
        phone { SignInScreen(initialCode = "K7P29XQM", redeem = { Redeem.Fail("") }) }
    }

    @Test fun gravandoEscuro() = night("N-Gravando", t = 0.9f) {
        phone {
            RecordingScreen(
                RecState("r1", RecStatus.Recording, 768_000, 0.62f, List(64) { i -> 0.35f + 0.6f * ((i * 37) % 11) / 10f }, 12),
                object : RecordingActions {},
                transcript = VoiceProgress("…se o Rafael entrar com os 30%, a gente abre Pinheiros em março sem empréstimo.", 12, null, null),
            )
        }
    }

    @Test fun memoriaEscura() = night("N-Memoria") {
        phone { MemoryScreen(memory, object : MemoryActions {}, today = today) }
    }

    @Test fun ajustesEscuro() = night("N-Ajustes") {
        phone {
            Box(Modifier.fillMaxSize().background(Lumen.Shadow.copy(alpha = .32f)), contentAlignment = Alignment.BottomCenter) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).background(Lumen.Ground).padding(top = 24.dp)) {
                    SettingsContent(
                        Account("7", "ana", "Ana Souza", admin = true), AppInfo("server", true, 64, false), notificationsOn = true,
                        server = "https://elumem.exemplo.com.br", version = "0.1.0", actions = object : SettingsActions {},
                    )
                }
            }
        }
    }
}
