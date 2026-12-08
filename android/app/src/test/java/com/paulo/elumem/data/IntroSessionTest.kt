package com.paulo.elumem.data

import android.app.Application
import android.content.Context
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The welcome story's flag: armed with the session for an account that never wrote (the server's `fresh`) and never
 * saw it on this phone, cleared when it was told, on sign-out, or when the server says the account wrote meanwhile.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class IntroSessionTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server
    private val ui get() = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)

    @Before fun setUp() {
        env = TestEnv()
        ui.edit().clear().commit()
    }

    @After fun tearDown() = env.close()

    private fun json(body: String) = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body)

    private fun code(extra: String = "") =
        json("""{"token":"T0k3n","user":{"id":"7","login":"ana","name":"Ana","admin":false}$extra}""")

    /** The process again: everything read back from what was stored. */
    private fun reload() {
        Session.reset()
        Session.account(ctx)
    }

    @Test fun aFreshAccountIsToHearTheStoryFromItsFirstSignedInFrame() = runBlocking {
        server.enqueue(code(""","fresh":true,"night":false"""))
        assertTrue(Api.redeem(ctx, "K7QM4XP9") is Redeem.Ok)
        assertEquals("7", Session.intro(ctx).value)
        // and whether the server reflects at night, for the story to promise it or not
        assertFalse(ui.getBoolean("night", true))
        // stored with the token: a new process still knows
        reload()
        assertEquals("T0k3n", Session.token(ctx))
        assertEquals("7", Session.intro(ctx).value)
    }

    @Test fun anAccountThatWroteOrAnOlderServerHearsNoStory() = runBlocking {
        server.enqueue(code(""","fresh":false,"night":true"""))
        assertTrue(Api.redeem(ctx, "K7QM4XP9") is Redeem.Ok)
        assertNull(Session.intro(ctx).value)
        assertTrue(ui.getBoolean("night", false))

        // an older server says neither
        server.enqueue(code())
        assertTrue(Api.redeem(ctx, "K7QM4XP9") is Redeem.Ok)
        assertNull(Session.intro(ctx).value)
        reload()
        assertNull(Session.intro(ctx).value)
    }

    @Test fun aPhoneThatAlreadyToldTheStoryToThisAccountDoesNotAgain() = runBlocking {
        ui.edit().putStringSet("intro_seen", setOf("7")).commit()
        server.enqueue(code(""","fresh":true"""))
        assertTrue(Api.redeem(ctx, "K7QM4XP9") is Redeem.Ok)
        assertNull(Session.intro(ctx).value)
    }

    @Test fun toldOnceTheStoryIsDoneAndRemembered() = runBlocking {
        ui.edit().putStringSet("intro_seen", setOf("3")).commit()
        server.enqueue(code(""","fresh":true"""))
        Api.redeem(ctx, "K7QM4XP9")
        assertEquals("7", Session.intro(ctx).value)

        Session.introDone(ctx)
        assertNull(Session.intro(ctx).value)
        assertEquals(setOf("3", "7"), Session.introSeen(ctx))
        reload()
        assertNull(Session.intro(ctx).value)
        assertEquals("T0k3n", Session.token(ctx))
    }

    @Test fun signingOutDropsTheFlagButNotWhatThePhoneSaw() = runBlocking {
        ui.edit().putStringSet("intro_seen", setOf("3")).commit()
        server.enqueue(code(""","fresh":true"""))
        Api.redeem(ctx, "K7QM4XP9")
        Session.clear(ctx)
        assertNull(Session.intro(ctx).value)
        assertEquals(setOf("3"), Session.introSeen(ctx))
        reload()
        assertNull(Session.intro(ctx).value)

        // the next account decides by itself
        server.enqueue(json("""{"token":"T2","user":{"id":"8","login":"bia","name":"Bia","admin":false},"fresh":true}"""))
        Api.redeem(ctx, "K7QM4XP9")
        assertEquals("8", Session.intro(ctx).value)
    }

    @Test fun theServerSayingTheyWroteMeanwhileClearsAPendingStory() = runBlocking {
        server.enqueue(code(""","fresh":true"""))
        Api.redeem(ctx, "K7QM4XP9")

        // still fresh: the story stays
        server.enqueue(json("""{"voice":"server","push":true,"user":{"id":"7","login":"ana","name":"Ana"},"fresh":true,"night":true}"""))
        Api.app(ctx)
        assertEquals("7", Session.intro(ctx).value)

        // they wrote on the web: the story is not told, and the night is as the server now says
        server.enqueue(json("""{"voice":"server","push":true,"user":{"id":"7","login":"ana","name":"Ana"},"fresh":false,"night":false}"""))
        Api.app(ctx)
        assertNull(Session.intro(ctx).value)
        assertTrue("7" in Session.introSeen(ctx))
        assertFalse(ui.getBoolean("night", true))
    }

    @Test fun anAnswerForAnotherAccountOrWithoutTheFieldLeavesTheStory() = runBlocking {
        server.enqueue(code(""","fresh":true"""))
        Api.redeem(ctx, "K7QM4XP9")
        server.enqueue(json("""{"voice":"server","push":true,"user":{"id":"7","login":"ana","name":"Ana"}}"""))
        Api.app(ctx)
        assertEquals("7", Session.intro(ctx).value)
        assertTrue(ui.getBoolean("night", true))
    }
}
