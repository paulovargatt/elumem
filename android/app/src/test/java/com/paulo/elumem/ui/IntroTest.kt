package com.paulo.elumem.ui

import android.app.Application
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.Md
import com.paulo.elumem.data.Account
import com.paulo.elumem.data.Intro
import com.paulo.elumem.data.PendingItem
import com.paulo.elumem.data.Redeem
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.components.EntrarStage
import com.paulo.elumem.ui.screens.IntroOverlay
import com.paulo.elumem.ui.screens.SignInScreen
import com.paulo.elumem.ui.screens.firstName
import com.paulo.elumem.ui.screens.greeting
import com.paulo.elumem.ui.screens.helloOf
import com.paulo.elumem.ui.screens.introTimes
import com.paulo.elumem.ui.screens.wordEnds
import com.paulo.elumem.ui.theme.ElumemTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
 * The welcome story: shown only to the account whose story is pending, four steps (three when the server does not
 * reflect at night), back one step at a time, every way out handing over with how it was left; the name it greets
 * with; and the hello under it, staged until the hand-off.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class IntroTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val ana = Account("7", "ana", "Ana Lúcia", false)
    private val done = ArrayList<Intro>()

    private fun story(night: Boolean = true, account: Account = ana) {
        rule.setContent { still { IntroOverlay(account, night, IntroAnchors(), onDone = { done += it }) } }
        rule.waitForIdle()
    }

    @Composable
    private fun still(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
            ElumemTheme(fonts = FontFamily.Default, reducedMotion = false, content = content)
        }
    }

    private fun next() {
        rule.onNodeWithText("Continuar").performClick()
        rule.waitForIdle()
    }

    private fun at(n: Int, of: Int) = rule.onNodeWithContentDescription("Passo $n de $of").assertIsDisplayed()

    @Test fun theStoryIsOnlyForTheAccountWhoseStoryIsPending() {
        assertSame(ana, introFor(ana, "7"))
        assertNull(introFor(ana, null))
        assertNull(introFor(ana, "8"))
        assertNull(introFor(null, "7"))
    }

    @Test fun fourStepsWhenTheServerReflectsAtNight() {
        story(night = true)
        at(1, 4)
        rule.onNodeWithText("Olá, Ana.").assertIsDisplayed()
        next(); at(2, 4)
        rule.onNodeWithText("Eu cuido do que fica pendente.").assertIsDisplayed()
        next(); at(3, 4)
        rule.onNodeWithText("À noite, eu penso no seu dia.").assertIsDisplayed()
        next(); at(4, 4)
        rule.onNodeWithText("Me conta: o que anda ocupando a sua cabeça?").assertIsDisplayed()
        // the last step asks; it has no Continuar and no Pular
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("Continuar")).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("Pular")).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithContentDescription("Falar com o Elumem").assertIsDisplayed()
        rule.onNodeWithContentDescription("Escrever para o Elumem").assertIsDisplayed()
        assertTrue(done.isEmpty())
    }

    @Test fun threeStepsWithoutTheNight() {
        story(night = false)
        at(1, 3)
        next(); at(2, 3)
        next(); at(3, 3)
        rule.onNodeWithText("Me conta: o que anda ocupando a sua cabeça?").assertIsDisplayed()
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("À noite, eu penso no seu dia.")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun backGoesOneStepBack() {
        story()
        next(); next()
        at(3, 4)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        at(2, 4)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        at(1, 4)
        assertTrue(done.isEmpty())
    }

    @Test fun skippingLandsOnTheChat() {
        story()
        next()
        rule.onNodeWithText("Pular").performClick()
        rule.waitForIdle()
        assertEquals(listOf(Intro.Land), done)
    }

    @Test fun theLastStepsWaysOut() {
        story()
        repeat(3) { next() }
        rule.onNodeWithContentDescription("Escrever para o Elumem").performClick()
        rule.waitForIdle()
        // once: the story is leaving
        rule.onNodeWithContentDescription("Falar com o Elumem").performClick()
        rule.waitForIdle()
        assertEquals(listOf(Intro.Type), done)
    }

    @Test fun talkingAndOnlyLooking() {
        story(night = false)
        repeat(2) { next() }
        rule.onNodeWithContentDescription("Falar com o Elumem").performClick()
        rule.waitForIdle()
        assertEquals(listOf(Intro.Record), done)
    }

    @Test fun onlyLooking() {
        story(night = false)
        repeat(2) { next() }
        rule.onNodeWithText("Agora não, só olhar").performClick()
        rule.waitForIdle()
        assertEquals(listOf(Intro.Land), done)
    }

    @Test fun noNameGreetsPlainly() {
        story(account = Account("9", "bia", "bia", false))
        rule.onNodeWithText("Olá!").assertIsDisplayed()
    }

    @Test fun theNameItGreetsWith() {
        assertEquals("Paulo", firstName(Account("1", "paulo", "Paulo Souza", false)))
        assertEquals("Ana", firstName(Account("1", "ana", "  Ana   Lúcia ", false)))
        // the login stands in for a name never given
        assertNull(firstName(Account("1", "paulo", "paulo", false)))
        assertNull(firstName(Account("1", "paulo", " ", false)))
        // an abbreviation first: the whole name, while it is short
        assertEquals("Dr. João", firstName(Account("1", "joao", "Dr. João", false)))
        assertNull(firstName(Account("1", "joao", "Dr. João Pedro de Albuquerque", false)))
        // one word too long to greet with
        assertNull(firstName(Account("1", "x", "A".repeat(30), false)))
        // a single letter is no name to greet with, the whole is
        assertEquals("J. Silva", firstName(Account("1", "x", "J. Silva", false)))
    }

    @Test fun theStagedOfferProposesTheNextTwoTimes() {
        val zone = ZoneId.of("America/Sao_Paulo")
        fun ms(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()
        assertEquals(listOf(ms(8, 18), ms(9, 9)), introTimes(ms(8, 10), zone))
        assertEquals(listOf(ms(9, 9), ms(9, 18)), introTimes(ms(8, 19), zone))
        // past midnight: today's evening first
        assertEquals(listOf(ms(9, 18), ms(10, 9)), introTimes(ms(9, 1), zone))
    }

    @Test fun theHelloIsStagedUntilTheHandOff() {
        val hello = ChatItem.Assistant(1, Md.parse("Olá, Ana! Eu sou o **Elumem**."), 0L, "Olá, Ana! Eu sou o **Elumem**.")
        val day = ChatItem.Day("Hoje", LocalDate.of(2026, 12, 8))
        // the lone hello: Elumem about to speak (the caret alone), then said a word at a time
        val held = greeting(listOf(day, hello), "")!!
        assertEquals(day, held[0])
        val live = held[1] as ChatItem.Streaming
        assertEquals("", live.text)
        assertEquals("unii", live.kind)
        assertEquals("Olá,", (greeting(listOf(day, hello), "Olá,")!![1] as ChatItem.Streaming).text)
        assertEquals("Olá, Ana! Eu sou o **Elumem**.", helloOf(listOf(day, hello)))
        // no hello yet: nothing to change
        assertEquals(listOf(day), greeting(listOf(day), ""))
        assertNull(helloOf(listOf(day)))
        // they already wrote (elsewhere): nothing staged at all
        val user = ChatItem.User(2, "Oi", emptyList(), 0L)
        assertNull(greeting(listOf(day, hello, user), ""))
        assertNull(helloOf(listOf(day, hello, user)))
        assertNull(greeting(listOf(day, hello, ChatItem.Pending(PendingItem("p", "text", "Oi", 0L, null))), ""))
    }

    @Test fun aHelloLeftMidRevealComesBackSaid() {
        // the reveal runs in the composition that started it: restored (the route came back, a rotation), it is said
        val scope = SaverScope { true }
        fun again(g: Greeting) = with(GreetingSaver) { restore(scope.save(g)!!) }
        assertEquals(Greeting.Done, again(Greeting.Reveal))
        assertEquals(Greeting.Hold, again(Greeting.Hold))
        assertEquals(Greeting.Done, again(Greeting.Done))
    }

    @Test fun theStoryStartsOnEntrarsStageThenSettlesItInItsPlace() {
        rule.mainClock.autoAdvance = false
        var signed by mutableStateOf(false)
        rule.setContent {
            ElumemTheme(fonts = FontFamily.Default, reducedMotion = false) {
                if (signed) IntroOverlay(ana, true, IntroAnchors(), onDone = {})
                else SignInScreen(initialCode = "K7P29XQM", redeem = { Redeem.Fail("") })
            }
        }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        fun mark() = rule.onNodeWithContentDescription("Elumem").fetchSemanticsNode().boundsInRoot
        val entrar = mark()
        signed = true
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        // the crossfade shows one stage: the story's mark where Entrar's is, as big
        val first = mark()
        assertEquals(entrar.center.x, first.center.x, 2f)
        assertEquals(entrar.center.y, first.center.y, 2f)
        assertEquals(entrar.width, first.width, 2f)
        rule.mainClock.advanceTimeBy(2_000)
        val home = mark()
        assertTrue("the stage settled lower: ${entrar.center.y} → ${home.center.y}", home.center.y > entrar.center.y + 100f)
        // taken once: nothing left for a later story
        assertNull(EntrarStage.take(SystemClock.uptimeMillis()))
    }

    @Test fun withoutEntrarJustSeenTheStageIsInItsPlaceAtOnce() {
        rule.mainClock.autoAdvance = false
        // an Entrar long gone (the app reopened on the story): ignored
        EntrarStage.seen(EntrarStage.Spot(Offset(412f, 100f), 400f, SystemClock.uptimeMillis() - 60_000))
        rule.setContent { ElumemTheme(fonts = FontFamily.Default, reducedMotion = false) { IntroOverlay(ana, true, IntroAnchors(), onDone = {}) } }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        val first = rule.onNodeWithContentDescription("Elumem").fetchSemanticsNode().boundsInRoot
        rule.mainClock.advanceTimeBy(2_000)
        val home = rule.onNodeWithContentDescription("Elumem").fetchSemanticsNode().boundsInRoot
        assertEquals(home.center.y, first.center.y, 2f)
        assertEquals(home.width, first.width, 2f)
    }

    @Test fun theMarkIsNoButtonWhereATapReplaysNothing() {
        // the marks frozen (as with animations off): no scene to replay, so no button
        story()
        rule.onNodeWithContentDescription("Elumem").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    }

    @Test fun aLargeFontNeverCutsTheLine() {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 2f)) {
                still { IntroOverlay(ana, true, IntroAnchors(), onDone = {}, initialStep = 1) }
            }
        }
        rule.waitForIdle()
        val line = "Você diz o que precisa fazer. Eu sugiro a hora e te lembro, mesmo sem internet."
        val got = ArrayList<TextLayoutResult>()
        rule.onNodeWithText(line).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(got)
        val layout = got.single()
        assertTrue("${layout.lineCount} lines", layout.lineCount > 3)
        assertFalse(layout.hasVisualOverflow)
        assertFalse((0 until layout.lineCount).any { layout.isLineEllipsized(it) })
    }

    @Test fun theHelloIsSaidAWordAtATime() {
        assertEquals(listOf(4, 9, 12), wordEnds("Olá, Ana! Eu"))
        assertEquals(listOf(3, 7, 8), wordEnds("Olá\n\nEu "))
        assertEquals(emptyList<Int>(), wordEnds(""))
    }
}
