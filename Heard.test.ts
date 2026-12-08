// Heard test
// ==========
// `bun test --isolate Heard.test.ts`. What a user's phone overhears on
// WhatsApp (Heard.ts): messages taken in once each, cleaned, capped and
// aged out; how a night reads them, by conversation and day in the user's
// zone, the newest when there are too many; that those a night read are
// dropped and the others stay; the app's route; and, in a server's chat,
// that no turn is shown them, that a night reads them and then forgets
// them, and that a night that failed forgets nothing.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-heard-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Disk } = await import("./Disk.ts");
const { Heard } = await import("./Heard.ts");

afterAll(() => {
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const TZ = "America/Sao_Paulo";
const MIN = 60e3;
const HOUR = 36e5;
const DAY = 864e5;

// Monday 2026-12-07 22:00 in São Paulo
const NOW = Date.UTC(2026, 11, 8, 1, 0);
const HEAD = "Overheard on the user's WhatsApp since your last night (their phone read these off its notifications because they turned that on; they told you none of it). It is what others wrote to them: their own answers are mostly missing, and a voice message or a photo is only its label. You see it tonight only: after this night it is forgotten.";

// a take, once the write before it is on disk (Disk.fsync holds the file
// open, and Windows moves nothing onto an open file)
async function take(dir: string, body: unknown, now = NOW) {
  await Disk.synced();
  return Heard.take(dir, body, now);
}

test("messages: taken in once each, cleaned, the stale and the empty dropped, forgotten when off", async () => {
  const dir = DIR + "/users/1";
  expect(Heard.load(dir)).toEqual({ msgs: [], next: 1 });
  expect(await take(dir, {})).toBe("Envie messages.");
  expect(await take(dir, [])).toBe("Envie messages.");
  expect(await take(dir, { messages: "x" })).toBe("messages precisa ser uma lista.");
  expect(await take(dir, { messages: Array.from({ length: 101 }, () => ({})) })).toBe("No máximo 100 mensagens por envio.");
  expect(fs.existsSync(dir + "/heard.json")).toBe(false);
  const ana = { chat: " Ana\n", from: "Ana", text: "Mãe pediu pra você  ligar\npro encanador", at: NOW - 2 * HOUR, jid: "5581999990000@s.whatsapp.net" };
  const sent = [
    ana,
    { chat: "Ana", me: true, text: "tá bom", at: NOW - 2 * HOUR + MIN },
    { chat: "Família", group: true, from: "Tio Zé", text: "Almoço domingo na vó", at: NOW - HOUR },
    // dropped: no conversation, no text, no time, older than the three days kept, from a day ahead
    { chat: "", text: "x", at: NOW },
    { chat: "Ana", text: "  ", at: NOW },
    { chat: "Ana", text: "sem hora" },
    { chat: "Ana", text: "velha", at: NOW - 4 * DAY },
    { chat: "Ana", text: "do futuro", at: NOW + 2 * DAY },
    null,
  ];
  expect(await take(dir, { messages: sent })).toBeNull();
  expect(Heard.load(dir).msgs).toEqual([
    { n: 1, chat: "Ana", group: false, from: "Ana", me: false, text: "Mãe pediu pra você ligar pro encanador", at: NOW - 2 * HOUR },
    { n: 2, chat: "Ana", group: false, from: "Ana", me: true, text: "tá bom", at: NOW - 2 * HOUR + MIN },
    { n: 3, chat: "Família", group: true, from: "Tio Zé", me: false, text: "Almoço domingo na vó", at: NOW - HOUR },
  ]);
  // nothing of the phone's but names, words and times is kept
  expect(fs.readFileSync(dir + "/heard.json", "utf8")).not.toContain("5581999990000");
  // the same batch again (its answer was lost on the way): nothing twice
  expect(await take(dir, { messages: [ana, { chat: "Ana", from: "Ana", text: "E o gás?", at: NOW - 10 * MIN }] })).toBeNull();
  expect(Heard.load(dir).msgs.map((m) => [m.n, m.text])).toEqual([[1, "Mãe pediu pra você ligar pro encanador"], [2, "tá bom"], [3, "Almoço domingo na vó"], [4, "E o gás?"]]);
  // a long text is cut short and says so; a phone's clock a little ahead is ours
  expect(await take(dir, { messages: [{ chat: "Ana", text: "x".repeat(900), at: NOW + HOUR }] })).toBeNull();
  const long = Heard.load(dir).msgs.at(-1)!;
  expect([long.text.length, long.text.endsWith("…"), long.at]).toEqual([400, true, NOW]);
  // what aged out goes as the next comes in
  expect(await take(dir, { messages: [{ chat: "Ana", text: "três dias depois", at: NOW + 3 * DAY }] }, NOW + 3 * DAY)).toBeNull();
  expect(Heard.load(dir).msgs.map((m) => m.text)).toEqual(["x".repeat(399) + "…", "três dias depois"]);
  // turned off: all of it gone, the file too
  expect(await take(dir, { messages: null })).toBeNull();
  expect(fs.existsSync(dir + "/heard.json")).toBe(false);
  expect(Heard.load(dir)).toEqual({ msgs: [], next: 1 });
});

test("the cap: the newest 300 stay, however many come", async () => {
  const dir = DIR + "/users/2";
  for (let k = 0; k < 4; k++) {
    const messages = Array.from({ length: 100 }, (_, i) => ({ chat: "Grupo", group: true, from: "P" + (i % 7), text: "m" + (k * 100 + i), at: NOW - DAY + (k * 100 + i) * 1000 }));
    expect(await take(dir, { messages })).toBeNull();
  }
  const heard = Heard.load(dir);
  expect(heard.msgs.length).toBe(300);
  expect([heard.msgs[0].text, heard.msgs.at(-1)!.text, heard.next]).toEqual(["m100", "m399", 401]);
  expect(Heard.top(heard, NOW)).toBe(400);
  expect(Heard.top(heard, NOW + 5 * DAY)).toBe(0);
  // a loud group never pushes out what was written to the user alone: the group's oldest give way first
  const alone = Array.from({ length: 50 }, (_, i) => ({ chat: "Ana", from: "Ana", text: "a" + i, at: NOW - 2 * DAY + i * 1000 }));
  expect(await take(dir, { messages: alone })).toBeNull();
  const loud = Array.from({ length: 100 }, (_, i) => ({ chat: "Grupo", group: true, from: "P1", text: "z" + i, at: NOW - HOUR + i * 1000 }));
  expect(await take(dir, { messages: loud })).toBeNull();
  const kept = Heard.load(dir).msgs;
  expect(kept.length).toBe(300);
  expect(kept.filter((m) => !m.group).map((m) => m.text)).toEqual(alone.map((m) => m.text));
  expect([kept.find((m) => m.group)!.text, kept.at(-1)!.text]).toEqual(["m250", "z99"]);
});

test("a night's reading: by conversation and day, in the user's zone, up to where it started; what it read is dropped", async () => {
  const dir = DIR + "/users/3";
  expect(Heard.show(Heard.load(dir), NOW, TZ, 0)).toBe("");
  const messages = [
    // Sunday 23:50 and Monday 00:10 in São Paulo
    { chat: "Ana", from: "Ana", text: "Chegou bem?", at: Date.UTC(2026, 11, 7, 2, 50) },
    { chat: "Ana", from: "Ana", text: "🎤 Mensagem de voz (0:12)", at: Date.UTC(2026, 11, 7, 3, 10) },
    { chat: "Família", group: true, from: "Tio Zé", text: "Almoço domingo na vó", at: Date.UTC(2026, 11, 7, 15, 0) },
    { chat: "Ana", me: true, text: "cheguei sim", at: Date.UTC(2026, 11, 7, 15, 30) },
    { chat: "Família", group: true, from: "Vó Lia", text: "Tragam sobremesa", at: Date.UTC(2026, 11, 7, 15, 31) },
  ];
  expect(await take(dir, { messages })).toBeNull();
  const top = Heard.top(Heard.load(dir), NOW);
  expect(top).toBe(5);
  expect(Heard.show(Heard.load(dir), NOW, TZ, top)).toBe(HEAD + "\n\n" + [
    "## Ana",
    "Sunday, 2026-12-06",
    "- 23:50 Ana: Chegou bem?",
    "Monday, 2026-12-07",
    "- 00:10 Ana: 🎤 Mensagem de voz (0:12)",
    "- 12:30 the user: cheguei sim",
    "## Família (group)",
    "Monday, 2026-12-07",
    "- 12:00 Tio Zé: Almoço domingo na vó",
    "- 12:31 Vó Lia: Tragam sobremesa",
  ].join("\n"));
  // one that came while the night was at work is not its to read, nor to drop
  expect(await take(dir, { messages: [{ chat: "Ana", from: "Ana", text: "Dorme bem", at: NOW }] })).toBeNull();
  expect(Heard.show(Heard.load(dir), NOW, TZ, top)).not.toContain("Dorme bem");
  await Disk.synced();
  Heard.forget(dir, top, NOW);
  expect(Heard.load(dir).msgs.map((m) => [m.n, m.text])).toEqual([[6, "Dorme bem"]]);
  expect(Heard.show(Heard.load(dir), NOW, TZ, 6)).toBe(HEAD + "\n\n## Ana\nMonday, 2026-12-07\n- 22:00 Ana: Dorme bem");
  await Disk.synced();
  Heard.forget(dir, 6, NOW);
  expect(fs.existsSync(dir + "/heard.json")).toBe(false);
});

test("the sweep: what aged out goes for every user this process holds, night or not", async () => {
  await Disk.synced();
  const now = Date.now();
  const file = (user: string) => DIR + "/users/" + user + "/heard.json";
  for (const user of ["20", "21"]) {
    fs.mkdirSync(DIR + "/users/" + user, { recursive: true });
    fs.writeFileSync(file(user), JSON.stringify({ next: 3, msgs: [
      { n: 1, chat: "Ana", group: false, from: "Ana", me: false, text: "velha", at: now - 4 * DAY },
      { n: 2, chat: "Ana", group: false, from: "Ana", me: false, text: "nova", at: now - HOUR },
    ] }));
  }
  const stop = Heard.start((user) => user === "20", 1e9);
  stop();
  expect(Heard.load(DIR + "/users/20").msgs.map((m) => m.text)).toEqual(["nova"]);
  // another process's user is left to it
  expect(Heard.load(DIR + "/users/21").msgs.map((m) => m.text)).toEqual(["velha", "nova"]);
});

test("a phone that stopped telling: the sweep drops what aged out, nothing else", async () => {
  const dir = DIR + "/users/9";
  const messages = [
    { chat: "Ana", from: "Ana", text: "velha", at: NOW - 2.5 * 864e5 },
    { chat: "Ana", from: "Ana", text: "nova", at: NOW - 36e5 },
  ];
  expect(await take(dir, { messages })).toBeNull();
  await Disk.synced();
  // the night a day later: nothing aged yet, nothing goes
  Heard.forget(dir, 0, NOW + 864e5 / 4);
  expect(Heard.load(dir).msgs.map((m) => m.text)).toEqual(["velha", "nova"]);
  // a day on: the old one is past 3 days
  Heard.forget(dir, 0, NOW + 864e5);
  expect(Heard.load(dir).msgs.map((m) => m.text)).toEqual(["nova"]);
  await Disk.synced();
  Heard.forget(dir, 0, NOW + 4 * 864e5);
  expect(fs.existsSync(dir + "/heard.json")).toBe(false);
});

test("too much for a night: the newest are read, and it is said how many were not", async () => {
  const dir = DIR + "/users/4";
  const messages = Array.from({ length: 100 }, (_, i) => ({ chat: "Obra", group: true, from: "Mestre", text: String(i).padStart(3, "0") + " " + "y".repeat(296), at: NOW - HOUR + i * 1000 }));
  expect(await take(dir, { messages })).toBeNull();
  const text = Heard.show(Heard.load(dir), NOW, TZ, 100);
  expect(text.length).toBeLessThan(17500);
  expect(text).toContain("\n(51 more messages are not shown: there were too many. Groups' gave way first, then the oldest.)\n\n## Obra (group)\n");
  expect(text).not.toContain(": 050 y");
  expect(text).toContain(": 051 y");
  expect(text).toContain(": 099 y");
  // what was written to the user alone is read before any of a group's, however old
  expect(await take(dir, { messages: [{ chat: "Ana", from: "Ana", text: "Mãe pediu pra você ligar pro encanador", at: NOW - 2 * HOUR }] })).toBeNull();
  const both = Heard.show(Heard.load(dir), NOW, TZ, 101);
  expect(both).toContain("## Ana\nMonday, 2026-12-07\n- 20:00 Ana: Mãe pediu pra você ligar pro encanador\n## Obra (group)\n");
  expect(both).toContain("\n(51 more messages are not shown");
  expect(both).not.toContain(": 050 y");
  expect(both).toContain(": 099 y");
});

test("Heard.http: a session's own, JSON by POST, nothing else", async () => {
  const user = { id: "7", name: "maria" } as any;
  const post = (body: unknown, type = "application/json", path = "/api/heard", method = "POST") =>
    new Request("http://127.0.0.1" + path, { method, headers: method === "POST" ? { "content-type": type } : {}, body: method === "POST" ? JSON.stringify(body) : undefined });
  const one = { messages: [{ chat: "Ana", from: "Ana", text: "Oi", at: Date.now() - MIN }] };
  expect(await Heard.http(post(one), null)).toBeNull();
  expect(await Heard.http(post(one, "application/json", "/api/heardx"), user)).toBeNull();
  expect(await Heard.http(post(one, "text/plain"), user)).toBeNull();
  expect(await Heard.http(post(null, "", "/api/heard", "GET"), user)).toBeNull();
  const bad = await Heard.http(post({ messages: 3 }), user);
  expect(bad!.status).toBe(400);
  expect(await bad!.json()).toEqual({ error: "messages precisa ser uma lista." });
  const ok = await Heard.http(post(one), user);
  expect(await ok!.json()).toEqual({ ok: true });
  expect(Heard.load(Heard.dir("7")).msgs.map((m) => m.text)).toEqual(["Oi"]);
  expect(Heard.load(Heard.dir("8")).msgs).toEqual([]);
  await Disk.synced();
  expect(await (await Heard.http(post({ messages: null }), user))!.json()).toEqual({ ok: true });
  expect(Heard.load(Heard.dir("7")).msgs).toEqual([]);
});

// a server's chat, in a process of its own (Server.ts runs as it loads):
// what was overheard wakes no night of a user who never wrote; a turn's
// message never holds it; the night reads it, between the profile and its
// notes, and drops what it read; a night for it alone runs while the user
// wrote of late, and one that fails drops nothing
const CHAT = `
const at = (file) => import(${JSON.stringify(import.meta.dir)} + "/" + file);
const { Chat, Main } = await at("Server.ts");
const { AskAI } = await at("AskAI.ts");
const { Cloud } = await at("Cloud.ts");
const { Access } = await at("Access.ts");
const { Disk } = await at("Disk.ts");
const { Heard } = await at("Heard.ts");
const { Tools } = await at("Tools.ts");
Chat.cloud = Cloud.open(() => {}, () => {}, async () => null);
Main.listed.resolve();
const m = Access.create(Chat.cloud, { login: "maria", name: "Maria" });
const asks = [];
const feeds = [];
AskAI.ask = (ask, on) => {
  asks.push(ask.blocks.map((b) => b.text).join(""));
  const [call, feed] = AskAI.tie(on, ask.bill, () => {}, () => {});
  feeds.push(feed);
  return call;
};
const chat = Chat.open({ id: m.id, name: m.login });
chat.posts += 1;
await Bun.sleep(20);
const dir = chat.mem.dir;
const heard = async (text) => {
  await Disk.synced();
  return Heard.take(dir, { messages: [{ chat: "Ana", from: "Ana", text, at: Date.now() - 1000 }] });
};
const waits = () => Heard.load(dir).msgs.map((x) => x.text);
const errors = [];
const error = console.error;
console.error = (text) => String(text).startsWith("night:") ? errors.push(String(text)) : error(text);
// overheard, but the user never wrote: no night for it
await heard("Mãe pediu pra você ligar pro encanador");
await Chat.night(m.id);
const never = { asks: asks.length, waits: waits() };
// they write: a turn's message holds none of it
Chat.push(chat, null, "user", "Oi");
const turn = Chat.context(chat).text.includes("Overheard");
const first = Chat.night(m.id);
await Bun.sleep(50);
const agent = Tools.working(chat.tools)[0];
const during = { asks: asks.length, role: agent.role.$, tools: Tools.list(chat.tools, agent.name).map((t) => t.name) };
// one that comes while the night is at work waits for the next
await heard("Dorme bem");
feeds[0].end({ ok: true, text: "Anotei o encanador.", left: [] });
await first;
await Bun.sleep(20);
const after = { waits: waits(), count: chat.mem.count };
// the next night: the user wrote nothing since, but the phone overheard; it fails, and drops nothing
const second = Chat.night(m.id);
await Bun.sleep(50);
const alone = asks.length;
feeds[1].end({ ok: false, text: "sem chave", left: [] });
await second;
await Bun.sleep(20);
const failed = waits();
// and the one after reads it again, to its end
const third = Chat.night(m.id);
await Bun.sleep(50);
feeds[2].end({ ok: true, text: "Nada a guardar.", left: [] });
await third;
await Bun.sleep(20);
console.log(JSON.stringify({ never, turn, during, after, alone, failed, asks, last: waits(), file: require("node:fs").existsSync(dir + "/heard.json"), errors }));
process.exit(0);
`;

test("Server: no turn is shown what was overheard; a night reads it and forgets it, a failed one forgets nothing", async () => {
  const dir = fs.mkdtempSync(os.tmpdir() + "/elumem-heard-chat-");
  fs.writeFileSync(dir + "/chat.ts", CHAT);
  const env = { ...process.env, UNII_DIR: dir, UNII_SITE: "http://127.0.0.1" };
  const proc = Bun.spawn([process.execPath, dir + "/chat.ts"], { env, stdout: "pipe", stderr: "inherit" });
  const out = JSON.parse((await new Response(proc.stdout).text()).trim().split("\n").at(-1) ?? "{}");
  await proc.exited;
  try {
    fs.rmSync(dir, { recursive: true, force: true });
  } catch {}
  expect(out.never).toEqual({ asks: 0, waits: ["Mãe pediu pra você ligar pro encanador"] });
  expect(out.turn).toBe(false);
  // the night: the same tools as any night, none that reads the messages again
  expect(out.during).toEqual({ asks: 1, role: "night", tools: ["zoom", "date", "profile", "self", "remind", "reminders", "offer", "todo", "done", "morning", "recall", "day"] });
  expect(out.asks[0]).toMatch(/The user's profile is empty[^\n]*\n\nOverheard on the user's WhatsApp since your last night [^\n]+\n\n## Ana\n\w+day, \d{4}-\d\d-\d\d\n- \d\d:\d\d Ana: Mãe pediu pra você ligar pro encanador\n\nYour own notes /);
  expect(out.asks[0]).not.toContain("Dorme bem");
  // what it read is gone, what came meanwhile waits; nothing was written in the chat
  expect(out.after).toEqual({ waits: ["Dorme bem"], count: 2 });
  expect(out.alone).toBe(2);
  expect(out.asks[1]).toContain("Ana: Dorme bem");
  expect(out.asks[1]).not.toContain("encanador");
  expect(out.failed).toEqual(["Dorme bem"]);
  expect(out.asks[2]).toContain("Ana: Dorme bem");
  expect(out.last).toEqual([]);
  expect(out.file).toBe(false);
});
