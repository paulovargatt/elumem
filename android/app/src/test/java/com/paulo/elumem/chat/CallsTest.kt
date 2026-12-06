package com.paulo.elumem.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallsTest {
    @Test fun readsKnownTools() {
        val zoom = Calls.parse("zoom {\"id\":64,\"n\":32}")
        assertEquals("zoom", zoom.name)
        assertEquals("#64+32", zoom.head)
        assertEquals("#6", Calls.parse("date {\"id\":6}").head)
        assertEquals("FireAnt", Calls.parse("zoom {\"id\":\"FireAnt\"}").head)

        val shell = Calls.parse("mcp__unii__shell {\"command\":\"ls -la\",\"device\":\"mac\"}")
        assertEquals("shell", shell.name)
        assertEquals("ls -la", shell.head)
        assertEquals("mac", shell.device)
        assertEquals("ls -la · mac", Calls.line(shell))

        assertEquals("a.kt:4-7", Calls.parse("read {\"path\":\"a.kt\",\"offset\":4,\"limit\":4}").head)
        assertEquals("a.kt, b.kt", Calls.parse("edit {\"edits\":[{\"path\":\"a.kt\"},{\"path\":\"b.kt\"},{\"path\":\"a.kt\"}]}").head)

        val spawn = Calls.parse("spawn {\"tasks\":[\"um\",\"dois\\n\"],\"effort\":\"low\"}")
        assertEquals("2 agents · low", spawn.head)
        assertEquals(listOf(MdBlock.Code("", "um"), MdBlock.Code("", "dois")), spawn.blocks)
    }

    @Test fun anyOtherToolShowsShortArgsAndBlocks() {
        val c = Calls.parse("web_search {\"query\":\"elumem android\"}")
        assertEquals("web_search", c.name)
        // a string with spaces is no "word": it goes in a block, unlabelled as the only key
        assertEquals("", c.head)
        assertEquals(listOf(MdBlock.Code("", "elumem android")), c.blocks)
        val d = Calls.parse("lookup {\"q\":\"bend\",\"n\":3,\"text\":\"two words\"}")
        assertEquals("\"bend\" 3", d.head)
        assertEquals(listOf(MdBlock.Code("text", "two words")), d.blocks)
    }

    @Test fun aStreamingInputReadsAsFarAsItGoes() {
        assertEquals("#64", Calls.parse("zoom {\"id\":64,").head)
        assertEquals("ls -l", Calls.parse("shell {\"command\":\"ls -l").head)
        assertEquals("", Calls.parse("shell {\"comm").head)
        assertEquals("shell", Calls.parse("shell {").name)
        // not a call at all: shown raw
        val raw = Calls.parse("zoom ")
        assertEquals("", raw.name)
        assertEquals("zoom ", raw.head)
    }

    @Test fun reportsReadTheirNameAndReplies() {
        assertEquals(Report("FireAnt", "Feito: 3 arquivos."), Calls.report("[FireAnt]\nFeito: 3 arquivos.\n\nFull chat: zoom(\"FireAnt\")"))
        assertEquals(Report("FireAnt", "sem rodapé"), Calls.report("[FireAnt] sem rodapé"))
        assertNull(Calls.report("sem nome"))
    }
}
