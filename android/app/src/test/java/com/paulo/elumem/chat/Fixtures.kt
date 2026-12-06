package com.paulo.elumem.chat

/** Server frames from protocol-android.md (§5, §18), one JSON message per line. */
object Fixtures {
    /** §5.1/§18.1: what a socket hears on open (state, knows, view, live). */
    val COLD_START = """
        {"${'$'}":"state","busy":false,"wait":"","agents":[],"pick":{"vendor":"claude-api","model":"sonnet-5.5","effort":"medium","speed":"slow"},"vendors":["claude-api"],"models":["opus-5.5","sonnet-5.5"],"bills":false,"credits":null,"importing":null}
        {"${'$'}":"know","nodes":{"0+64":{"text":"Paulo set up **Elumem**; discussed backups, the Android app","to":"2026-11-02T18:40:11.512Z"}}}
        {"${'$'}":"know","nodes":{"64+32":{"text":"Planned the backup script","to":"2026-11-20T10:00:00.000Z"}}}
        {"${'$'}":"know","whole":{"100":{"kind":"user","text":"oi","date":"2026-12-05T12:00:00.000Z"}}}
        {"${'$'}":"know","nodes":{"100+1":{"text":"user: oi","to":"2026-12-05T12:00:00.000Z"}}}
        {"${'$'}":"know","whole":{"101":{"kind":"unii","text":"Olá! **Tudo certo.**","date":"2026-12-05T12:00:05.000Z"}}}
        {"${'$'}":"know","whole":{"102":{"kind":"tool","text":"zoom {\"id\":64,\"n\":32}","date":"2026-12-06T09:00:00.000Z"}}}
        {"${'$'}":"know","whole":{"103":{"kind":"echo","text":"64+16|backups\n80+16|android","date":"2026-12-06T09:00:01.000Z"}}}
        {"${'$'}":"know","whole":{"104":{"kind":"user","text":"oi, tudo bem?","date":"2026-12-06T12:00:00.000Z"}}}
        {"${'$'}":"know","whole":{"105":{"kind":"user","text":"olha isso","date":"2026-12-06T12:00:03.000Z","images":["9f86d081884c7d65.jpeg"]}}}
        {"${'$'}":"view","parts":[[0,64],[64,32],[96,4],[100,1],[101,1],[102,1],[103,1],[104,1],[105,1]],"turn":102}
        {"${'$'}":"live","live":[]}
    """.trimIndent()

    /** §18.2: a message sent, then a streamed reply with a tool call. */
    val REPLY = """
        {"${'$'}":"entry","id":106,"kind":"user","text":"e o backup?","date":"2026-12-06T12:01:00.000Z"}
        {"${'$'}":"state","busy":true,"wait":"","agents":[]}
        {"${'$'}":"view","parts":[[0,64],[64,32],[96,4],[100,1],[101,1],[102,1],[103,1],[104,1],[105,1],[106,1]],"turn":102}
        {"${'$'}":"state","busy":true,"wait":"sonnet-5.5","agents":[]}
        {"${'$'}":"delta","kind":"mind","text":"The user"}
        {"${'$'}":"delta","kind":"mind","text":" asks about backups"}
        {"${'$'}":"delta","kind":"unii","text":"Deixa eu "}
        {"${'$'}":"delta","kind":"unii","text":"lembrar…"}
        {"${'$'}":"state","busy":true,"wait":"","agents":[]}
        {"${'$'}":"delta","kind":"tool","text":"zoom ","fresh":true}
        {"${'$'}":"delta","kind":"tool","text":"{\"id\":64,"}
        {"${'$'}":"entry","kind":"mind","text":"The user asks about backups"}
        {"${'$'}":"live","live":[]}
        {"${'$'}":"entry","id":107,"kind":"unii","text":"Deixa eu lembrar…","date":"2026-12-06T12:01:05.000Z"}
        {"${'$'}":"live","live":[{"kind":"tool","text":"zoom {\"id\":64,\"n\":32}"}]}
        {"${'$'}":"entry","id":108,"kind":"tool","text":"zoom {\"id\":64,\"n\":32}","date":"2026-12-06T12:01:06.000Z"}
        {"${'$'}":"entry","id":109,"kind":"echo","text":"64+16|backups\n80+16|android","date":"2026-12-06T12:01:06.000Z"}
        {"${'$'}":"live","live":[]}
        {"${'$'}":"entry","id":110,"kind":"unii","text":"O backup roda às 3h.","date":"2026-12-06T12:01:09.000Z"}
        {"${'$'}":"live","live":[]}
        {"${'$'}":"state","busy":false,"wait":"","agents":[]}
    """.trimIndent()

    /** §18.3: the halves of [64,32], after a zoom read. */
    val ZOOM = """
        {"${'$'}":"know","nodes":{"64+16":{"text":"Backups: rsync to the NAS","to":"2026-11-10T10:00:00.000Z"}}}
        {"${'$'}":"know","nodes":{"80+16":{"text":"Android app plans","to":"2026-11-20T10:00:00.000Z"}}}
        {"${'$'}":"zoom","id":64,"n":32,"parts":[[64,16],[80,16]]}
    """.trimIndent()

    fun frames(s: String): List<ServerMsg> = s.lines().filter { it.isNotBlank() }.map { ServerMsg.parse(it)!! }

    fun ChatView.hearAll(s: String): List<SocketAct> = frames(s).flatMap { hear(it) }
}
