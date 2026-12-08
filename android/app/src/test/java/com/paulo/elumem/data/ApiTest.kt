package com.paulo.elumem.data

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ApiTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server

    @Before fun setUp() { env = TestEnv() }
    @After fun tearDown() = env.close()

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test fun redeemOkStoresTheSession() = runBlocking {
        server.enqueue(json(200, """{"token":"T0k3n","user":{"id":"7","login":"ana","name":"Ana","admin":false},"extra":1}"""))
        server.enqueue(json(200, """{"name":"Elumem","signup":"code","voice":"server","push":true}"""))

        val r = Api.redeem(ctx, " K7QM-4XP9 ")
        assertEquals(Redeem.Ok(Account("7", "ana", "Ana", false)), r)
        assertEquals("T0k3n", Session.token(ctx))
        assertEquals(Account("7", "ana", "Ana", false), Session.account(ctx).value)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/code", req.requestUrl!!.encodedPath)
        assertNull(req.getHeader("Authorization"))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("K7QM-4XP9", body["code"]!!.jsonPrimitive.content)
        assertTrue(body["device"]!!.jsonPrimitive.content.contains("Android"))

        // from now on every call carries the token
        Api.app(ctx)
        assertEquals("Bearer T0k3n", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun aRedeemSurvivesItsCallerGoingAway() = runBlocking {
        // the server spends the code as it answers: the screen going away (rotation) must not lose the session
        server.enqueue(
            json(200, """{"token":"T0k3n","user":{"id":"7","login":"ana","name":"Ana","admin":false}}""")
                .setHeadersDelay(400, java.util.concurrent.TimeUnit.MILLISECONDS),
        )
        val job = launch(kotlinx.coroutines.Dispatchers.IO) { Api.redeem(ctx, "K7QM-4XP9") }
        server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)!!
        job.cancel()
        withTimeout(5_000) { Session.account(ctx).first { it != null } }
        assertEquals("T0k3n", Session.token(ctx))
    }

    @Test fun redeemFailures() = runBlocking {
        server.enqueue(json(400, """{"error":"Código inválido ou expirado."}"""))
        assertEquals(Redeem.Fail("Código inválido ou expirado."), Api.redeem(ctx, "X"))
        server.enqueue(json(403, """{"error":"Seu acesso ao Elumem está bloqueado. Fale com o administrador."}"""))
        assertEquals(Redeem.Fail("Seu acesso ao Elumem está bloqueado. Fale com o administrador."), Api.redeem(ctx, "X"))
        server.enqueue(json(429, """{"error":"Muitas tentativas. Tente de novo em 15 minutos."}"""))
        assertEquals(Redeem.Fail("Muitas tentativas. Tente de novo em 15 minutos."), Api.redeem(ctx, "X"))
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"))
        assertEquals(Redeem.Fail(ctx.getString(com.paulo.elumem.R.string.err_server)), Api.redeem(ctx, "X"))
        assertNull(Session.token(ctx))
        assertNull(Session.account(ctx).value)

        server.shutdown()
        assertEquals(Redeem.Fail(ctx.getString(com.paulo.elumem.R.string.err_network)), Api.redeem(ctx, "X"))
    }

    @Test fun appInfo() = runBlocking {
        env.signIn()
        server.enqueue(json(200, """{"name":"Elumem","signup":"code","voice":"device","push":true,
            "user":{"id":"7","login":"ana","name":"Ana Paula","admin":false},"quota":{"blocked":false,"pct":42}}"""))
        assertEquals(AppInfo("device", true, 42, false), Api.app(ctx))
        assertEquals("Ana Paula", Session.account(ctx).value?.name) // kept in step with the server
        assertEquals("/api/app", server.takeRequest().requestUrl!!.encodedPath)

        server.enqueue(json(200, """{"voice":"server","push":false,"quota":{"blocked":true,"pct":null}}"""))
        assertEquals(AppInfo("server", false, null, true), Api.app(ctx))
        server.enqueue(MockResponse().setResponseCode(500))
        assertNull(Api.app(ctx))
    }

    @Test fun pushRoutes() = runBlocking {
        env.signIn()
        server.enqueue(json(200, """{"projectId":"elumem-1","gcmSenderId":"123","applicationId":"1:123:android:abc","apiKey":"AIza","storageBucket":"b","version":"0a1b2c3d4e5f"}"""))
        assertEquals(PushConfig("elumem-1", "123", "1:123:android:abc", "AIza", "b", "0a1b2c3d4e5f"), Api.pushConfig(ctx))
        server.enqueue(json(404, """{"error":"Push não configurado."}"""))
        assertNull(Api.pushConfig(ctx))
        server.takeRequest(); server.takeRequest()

        server.enqueue(json(200, """{"ok":true}"""))
        assertTrue(Api.registerPush(ctx, "fcm-token"))
        val reg = server.takeRequest()
        assertEquals("/api/push", reg.requestUrl!!.encodedPath)
        assertEquals("Bearer tok-123", reg.getHeader("Authorization"))
        val body = Json.parseToJsonElement(reg.body.readUtf8()).jsonObject
        assertEquals("fcm", body["platform"]!!.jsonPrimitive.content)
        assertEquals("fcm-token", body["token"]!!.jsonPrimitive.content)

        server.enqueue(json(400, """{"error":"Token de push inválido."}"""))
        assertFalse(Api.registerPush(ctx, "x"))
        server.takeRequest()

        server.enqueue(json(200, """{"ok":true}"""))
        assertTrue(Api.unregisterPush(ctx, "fcm-token"))
        val off = server.takeRequest()
        assertEquals("/api/push/off", off.requestUrl!!.encodedPath)
        assertEquals("fcm-token", Json.parseToJsonElement(off.body.readUtf8()).jsonObject["token"]!!.jsonPrimitive.content)
    }

    @Test fun transcribeSendsTheVoiceAct() = runBlocking {
        env.signIn()
        val audio = File(ctx.cacheDir, "seg.m4a").apply { writeBytes(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())) }
        server.enqueue(json(200, """{"text":"me lembra do backup"}"""))
        assertEquals("me lembra do backup", Api.transcribe(ctx, audio, "audio/mp4", "voice-1"))

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        val url = req.requestUrl!!
        assertEquals("/api/act", url.encodedPath)
        assertEquals("voice", url.queryParameter("$"))
        assertEquals("voice-1", url.queryParameter("id"))
        assertEquals("audio/mp4", url.queryParameter("type"))
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))
        assertArrayEquals(audio.readBytes(), req.body.readByteArray())

        server.enqueue(json(200, "{}")) // a replay after 7 days: no text
        assertEquals("", Api.transcribe(ctx, audio, "audio/mp4"))
        server.takeRequest()

        server.enqueue(json(400, """{"error":"A transcrição no servidor está desligada. Use o ditado do teclado do celular."}"""))
        try {
            Api.transcribe(ctx, audio, "audio/mp4")
            fail("should throw")
        } catch (e: ApiError) {
            assertEquals(400, e.status)
            assertEquals("A transcrição no servidor está desligada. Use o ditado do teclado do celular.", e.message)
        }
        server.takeRequest()

        server.enqueue(json(429, """{"error":"Too many requests: wait a moment."}"""))
        try {
            Api.transcribe(ctx, audio, "audio/mp4")
            fail("should throw")
        } catch (e: ApiError) {
            assertEquals(429, e.status)
        }
    }

    @Test fun sayBodyIsImagesThenText() = runBlocking {
        env.signIn()
        val a = File(ctx.cacheDir, "a.png").apply { writeBytes(ByteArray(10) { it.toByte() }) }
        val b = File(ctx.cacheDir, "b.jpg").apply { writeBytes(ByteArray(3) { 9 }) }
        server.enqueue(json(200, "{}"))
        Api.say(ctx, "say-1", listOf(a, b), "olha essas duas fotos")
        val req = server.takeRequest()
        val url = req.requestUrl!!
        assertEquals("say", url.queryParameter("$"))
        assertEquals("say-1", url.queryParameter("id"))
        assertEquals("10,3", url.queryParameter("sizes"))
        assertArrayEquals(a.readBytes() + b.readBytes() + "olha essas duas fotos".toByteArray(), req.body.readByteArray())

        server.enqueue(json(200, "{}"))
        Api.say(ctx, "say-2", emptyList(), "oi")
        val plain = server.takeRequest().requestUrl!!
        assertEquals("", plain.queryParameter("sizes")) // present even without images
    }

    @Test fun unauthorizedEndsTheSession() = runBlocking {
        env.signIn()
        server.enqueue(MockResponse().setResponseCode(401).setBody("sign in first"))
        try {
            Api.transcribe(ctx, File(ctx.cacheDir, "x").apply { writeText("x") }, "audio/mp4")
            fail("should throw")
        } catch (e: ApiError) {
            assertEquals(401, e.status)
        }
        withTimeout(5_000) { Session.account(ctx).first { it == null } }
        assertNull(Session.token(ctx))
    }

    @Test fun bearerOnlyGoesToTheServer() = runBlocking {
        env.signIn()
        val other = okhttp3.mockwebserver.MockWebServer().apply { start() }
        other.enqueue(MockResponse().setBody("x"))
        // same host, other port: not our server
        Api.client(ctx).newCall(okhttp3.Request.Builder().url(other.url("/elsewhere")).build()).execute().close()
        assertNull(other.takeRequest().getHeader("Authorization"))
        other.shutdown()
    }

    @Test fun signOutTellsTheServerAndForgets() = runBlocking {
        env.signIn()
        ctx.getSharedPreferences("push", 0).edit().putString("token", "fcm-1").commit()
        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        Session.signOut(ctx)
        // what the phone told of itself goes first, together, while the session still holds: as if the switches
        // went off; and its push
        val first = List(3) { server.takeRequest() }.associate { it.requestUrl!!.encodedPath to it }
        assertEquals(setOf("/api/senses", "/api/heard", "/api/push/off"), first.keys)
        assertEquals("""{"place":null,"events":null}""", first.getValue("/api/senses").body.readUtf8())
        assertEquals("""{"messages":null}""", first.getValue("/api/heard").body.readUtf8())
        for (r in first.values) assertEquals("Bearer tok-123", r.getHeader("Authorization"))
        val logout = server.takeRequest()
        assertEquals("/api/logout", logout.requestUrl!!.encodedPath)
        assertEquals("Bearer tok-123", logout.getHeader("Authorization"))
        assertNull(Session.account(ctx).value)
        assertNull(Session.token(ctx))
        assertNull(ctx.getSharedPreferences("push", 0).getString("token", null))
    }
}
