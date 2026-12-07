package com.paulo.elumem.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushPayloadTest {
    @Test fun notificationStyle() {
        // spec-server.md: notification {title, body} + data {type, title, body, at}
        val data = mapOf("type" to "reply", "title" to "Elumem", "body" to "Tudo certo com o backup.", "at" to "1765022400000")
        val m = PushPayload.parse(data, "Elumem", "Tudo certo com o backup.", now = 1)
        assertEquals(PushMessage("reply", "Elumem", "Tudo certo com o backup.", 1765022400000), m)
    }

    @Test fun dataStyle() {
        val m = PushPayload.parse(mapOf("type" to "reply", "title" to "Elumem", "body" to "  Oi!  ", "at" to "42"))
        assertEquals(PushMessage("reply", "Elumem", "Oi!", 42), m)
    }

    @Test fun reminderSaysWhichItIs() {
        val data = mapOf("type" to "reminder", "title" to "Lembrete", "body" to "Ligar para o João", "at" to "1796609644101", "rid" to "1", "due" to "1796609640000", "fid" to "2")
        assertEquals(PushMessage("reminder", "Lembrete", "Ligar para o João", 1796609644101, rid = 1, due = 1796609640000, fid = 2), PushPayload.parse(data))
        // an older server's: none of the three
        val old = PushPayload.parse(mapOf("type" to "reminder", "body" to "Ligar para o João", "at" to "5", "rid" to "x"))
        assertEquals(PushMessage("reminder", "Elumem", "Ligar para o João", 5), old)
    }

    @Test fun notificationOnly() {
        val m = PushPayload.parse(emptyMap(), null, "Teste de notificação do Elumem ✓", now = 7)
        assertEquals(PushMessage("reply", "Elumem", "Teste de notificação do Elumem ✓", 7), m)
    }

    @Test fun badTimeFallsBackToNow() {
        assertEquals(9L, PushPayload.parse(mapOf("body" to "x", "at" to "ontem"), now = 9)?.at)
    }

    @Test fun nothingToShow() {
        assertNull(PushPayload.parse(emptyMap()))
        assertNull(PushPayload.parse(mapOf("type" to "reply", "body" to "  "), "Elumem", ""))
    }
}
