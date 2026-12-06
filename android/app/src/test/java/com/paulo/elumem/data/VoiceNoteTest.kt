package com.paulo.elumem.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceNoteTest {
    @Test fun formatsMinutesAndHours() {
        assertEquals("[Nota de voz · 4:12]\n\noi", VoiceNote.format(252_900, "oi"))
        assertEquals("[Nota de voz · 0:05]\n\n", VoiceNote.format(5_000, ""))
        assertEquals("[Nota de voz · 59:59]\n\nx", VoiceNote.format(3_599_999, "x"))
        assertEquals("[Nota de voz · 1:02:03]\n\nx", VoiceNote.format(3_723_000, "x"))
        assertEquals("0:00", VoiceNote.clock(-10))
    }

    @Test fun roundTrips() {
        val transcript = "Reunião com a Ana.\n\nSegundo trecho: [colchetes] e · pontos."
        for (ms in listOf(0L, 1_000L, 252_000L, 3_600_000L, 3_723_000L, 36_000_000L)) {
            assertEquals(ms to transcript, VoiceNote.parse(VoiceNote.format(ms, transcript)))
        }
        // whole seconds survive; the rest is dropped
        assertEquals(252_000L to "a", VoiceNote.parse(VoiceNote.format(252_999, "a")))
        assertEquals(5_000L to "", VoiceNote.parse(VoiceNote.format(5_000, "")))
    }

    @Test fun rejectsOtherText() {
        assertNull(VoiceNote.parse("oi"))
        assertNull(VoiceNote.parse("veja: [Nota de voz · 4:12]\n\noi"))
        assertNull(VoiceNote.parse("[Nota de voz · 4:72]\n\noi"))
        assertNull(VoiceNote.parse("[Nota de voz · 1:75:00]\n\noi"))
        assertNull(VoiceNote.parse("[Nota de voz · 4:12] oi"))
    }
}
