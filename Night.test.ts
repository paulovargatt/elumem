// Night test
// ==========
// `bun test --isolate Night.test.ts`. What makes Elumem someone, beside
// what it knows of its user: its own notes (Profile.ts's second document,
// smaller, apart from the profile); the follow-ups nobody asked for
// (Remind.ts `own`: they wake it, once, by day, few a week, ended unsaid
// while the user answers none); and the night's reflection (Night.ts:
// whose night it is, once a night; Tools.ts's night role: what it is
// shown, which tools it gets, that nobody is shown or told of it), run
// by a server's chat only once its user wrote since the night before.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-night-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { AskAI } = await import("./AskAI.ts");
const { Clock, ZONE } = await import("./Clock.ts");
const config = await import("./Config.ts");
const { Disk } = await import("./Disk.ts");
const { Memory } = await import("./Memory.ts");
const { Night } = await import("./Night.ts");
const { Profile } = await import("./Profile.ts");
const { IGNORED, Remind } = await import("./Remind.ts");
const { Skills } = await import("./Skills.ts");
const { Tools } = await import("./Tools.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);

afterAll(() => {
  cloud.db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

function member(login: string): string {
  const m = Access.create(cloud, { login });
  if ("error" in m) {
    throw new Error(m.error);
  }
  return m.id;
}

// a section set, once the write before it is on disk: a flush holds the
// file open (Disk.fsync), and Windows moves nothing onto an open file
async function note_set(dir: string, section: string, text: string, doc: "profile" | "self" = "self") {
  await Disk.synced();
  return Profile.set(dir, section, text, doc);
}

// 2026-12-06 12:00 in São Paulo (UTC-3), a Sunday
const NOON = Date.UTC(2026, 11, 6, 15, 0);
const day = (d: number, h: number, min = 0) => "2026-12-" + String(d).padStart(2, "0") + "T" + String(h).padStart(2, "0") + ":" + String(min).padStart(2, "0");

test("Profile: Elumem's own notes are a document apart, smaller", async () => {
  const dir = DIR + "/users/notes";
  expect(Profile.notes(Profile.load(dir, "self"))).toBe("Your own notes (yours alone: the user never sees them) are empty.");
  expect(await note_set(dir, "Pensamentos", "Ela falou três vezes em largar a padaria (msgs 40, 77, 102).")).toMatchObject({ fail: false });
  expect(await note_set(dir, "identidade", "Maria.", "profile")).toMatchObject({ fail: false });
  expect(Profile.load(dir, "self")).toEqual({ pensamentos: "Ela falou três vezes em largar a padaria (msgs 40, 77, 102)." });
  expect(Profile.load(dir)).toEqual({ identidade: "Maria." });
  expect(fs.existsSync(dir + "/self.json")).toBe(true);
  expect(Profile.notes(Profile.load(dir, "self"))).toBe("Your own notes (yours alone: the user never sees them):\n\n## pensamentos\nEla falou três vezes em largar a padaria (msgs 40, 77, 102).");
  // its caps: a section's 1000 bytes, 3000 in all
  expect((await note_set(dir, "promessas", "x".repeat(1001))).text).toMatch(/a section holds 1000 bytes/);
  expect(await note_set(dir, "promessas", "x".repeat(1000))).toMatchObject({ fail: false });
  expect(await note_set(dir, "opiniões", "y".repeat(1000))).toMatchObject({ fail: false });
  expect((await note_set(dir, "piadas", "z".repeat(1000))).text).toMatch(/over its 3000/);
  // the profile's own are untouched
  expect(await note_set(dir, "trabalho", "w".repeat(1500), "profile")).toMatchObject({ fail: false });
  expect(await note_set(dir, "pensamentos", "")).toEqual({ text: "Removed section pensamentos.", fail: false });
  expect(Object.keys(Profile.load(dir, "self"))).toEqual(["promessas", "opiniões"]);
});

test("Remind: a follow-up of its own wakes it, once, by day, three a week at most", () => {
  const u = member("ivo");
  const a = Remind.add(cloud, u, { when: day(7, 10), text: "Perguntar da entrevista", own: true, mode: "say" }, NOON) as any;
  expect(a).toMatchObject({ own: true, mode: "wake", every: "" });
  expect(Remind.show(a)).toBe("#" + a.id + " · Monday, 2026-12-07 10:00 · once · your own · Perguntar da entrevista");
  expect(Remind.add(cloud, u, { when: day(7, 11), text: "x", own: true, every: "day" }, NOON)).toMatch(/comes once/);
  expect(Remind.add(cloud, u, { when: day(7, 7, 59), text: "x", own: true }, NOON)).toMatch(/by day, from 8:00 to 22:00/);
  expect(Remind.add(cloud, u, { when: day(7, 22), text: "x", own: true }, NOON)).toMatch(/by day/);
  const b = Remind.add(cloud, u, { when: day(8, 8), text: "b", own: true }, NOON) as any;
  const c = Remind.add(cloud, u, { when: day(9, 21, 59), text: "c", own: true }, NOON) as any;
  expect([b.own, c.own]).toEqual([true, true]);
  // a fourth within a week of the three, after them or before
  expect(Remind.add(cloud, u, { when: day(10, 10), text: "d", own: true }, NOON)).toMatch(/already have 3 follow-ups of your own within a week/);
  expect(Remind.add(cloud, u, { when: day(6, 20), text: "d", own: true }, NOON)).toMatch(/already have 3/);
  // the user's own count for nothing, and are held to no hour
  expect(Remind.add(cloud, u, { when: day(10, 23), text: "Tomar o remédio", every: "day" }, NOON)).toMatchObject({ own: false, mode: "say" });
  // a week on, the oldest two are out of the window
  expect(Remind.add(cloud, u, { when: day(15, 10), text: "e", own: true }, NOON)).toMatchObject({ own: true });
  // one fired still counts; one dropped doesn't
  expect(Remind.claim(cloud, a, NOON + 864e5)).toBe(true);
  expect(Remind.add(cloud, u, { when: day(10, 10), text: "d", own: true }, NOON)).toMatch(/already have 3/);
  expect(Remind.drop(cloud, b)).toBe(true);
  expect(Remind.drop(cloud, b)).toBe(false);
  expect(Remind.get(cloud, b.id)).toBe(null);
  expect(Remind.add(cloud, u, { when: day(10, 10), text: "d", own: true }, NOON)).toMatchObject({ own: true });
  // those fired since the user last wrote
  expect(IGNORED).toBe(2);
  expect(Remind.unanswered(cloud, u, NOON)).toBe(1);
  expect(Remind.unanswered(cloud, u, NOON + 864e5)).toBe(0);
  expect(Remind.unanswered(cloud, "x", 0)).toBe(0);
});

test("Night: whose night it is, by their zone, once a night; a blocked user's never", () => {
  const [sp, tokyo, blocked] = [member("ana"), member("ken"), member("bia")];
  Remind.zone_set(cloud, tokyo, "Asia/Tokyo");
  cloud.db.query("update members set blocked = 1 where user = ?").run(Number(blocked));
  const mine = (user: string) => [sp, tokyo, blocked].includes(user);
  // 04:00 in São Paulo, 16:00 in Tokyo
  const four = Date.UTC(2026, 11, 6, 7, 0);
  expect(Night.due(cloud, four, mine)).toEqual([sp]);
  expect(Night.due(cloud, four - 61 * 60e3, mine)).toEqual([]);
  expect(Night.due(cloud, four + 60 * 60e3, mine)).toEqual([]);
  // 03:30 in Tokyo
  expect(Night.due(cloud, Date.UTC(2026, 11, 6, 18, 30), mine)).toEqual([tokyo]);
  expect(Night.due(cloud, four, () => false)).toEqual([]);
  expect(Night.last(cloud, sp)).toBe(0);
  Night.mark(cloud, sp, four);
  expect(Night.last(cloud, sp)).toBe(four);
  expect(Night.due(cloud, four + 30 * 60e3, mine)).toEqual([]);
  expect(Night.due(cloud, four + 24 * 36e5, mine)).toEqual([sp]);
  Night.mark(cloud, sp, four + 24 * 36e5);
  expect(Night.last(cloud, sp)).toBe(four + 24 * 36e5);
  cloud.db.query("delete from users where id = ?").run(Number(sp));
  expect(cloud.db.query("select count(*) n from nights").get()).toEqual({ n: 0 });
});

test("Night.start: each user due is run, one at a time; one that fails is not tried all night", async () => {
  // a zone where it is 03:xx now
  const off = ((3 - new Date().getUTCHours() + 36) % 24) - 12;
  const zone = "Etc/GMT" + (off <= 0 ? "+" + -off : "-" + off);
  const [a, b] = [member("caio"), member("dora")];
  [a, b].forEach((user) => Remind.zone_set(cloud, user, zone));
  expect(Clock.wall(Date.now(), Remind.zone(cloud, a)).h).toBe(3);
  const ran: string[] = [];
  const errors: string[] = [];
  const error = console.error;
  console.error = (text: string) => String(text).startsWith("night:") && errors.push(String(text));
  let open = 0;
  const stop = Night.start(cloud, (user) => user === a || user === b, async (user) => {
    ran.push(user);
    expect((open += 1)).toBe(1);
    await Bun.sleep(5);
    open -= 1;
    if (user === a) {
      throw new Error("no key");
    }
    Night.mark(cloud, user);
  }, 5);
  await Bun.sleep(80);
  stop();
  console.error = error;
  expect(ran).toEqual([a, b]);
  expect(errors.length).toBe(1);
  expect(errors[0]).toContain("night: user " + a + " failed");
  expect(Night.last(cloud, a)).toBeGreaterThan(0);
});

test("Tools: the night's reflection sees the view and the turn's context, keeps the notes, schedules only its own; nobody is shown or told of it", async () => {
  const dir = DIR + "/users/night";
  fs.mkdirSync(dir, { recursive: true });
  const u = member("nina");
  const mem = Memory.load(dir, () => ({}) as any);
  const asks: any[] = [];
  const feeds: any[] = [];
  const ask = AskAI.ask;
  AskAI.ask = ((ask: any, on: any) => {
    asks.push(ask);
    const [call, feed] = AskAI.tie(on, ask.bill, () => {}, () => {});
    feeds.push(feed);
    return call;
  }) as any;
  const reports: string[] = [];
  const tools = Tools.serve(mem, {
    push    : (agent: any, kind: any, text: string) => void Memory.agent_push(mem, agent.name, kind, text),
    on      : () => {},
    report  : (agent: any) => void reports.push(agent.name),
    change  : () => {},
    pick    : () => config.PICK,
    // a turn stopped long ago stops no night
    halt    : () => AbortSignal.abort(),
    skills  : Skills.of(cloud, u, dir),
    context : () => ({ text: "Now: Sunday, 2026-12-06 04:00 (America/Sao_Paulo)\n\n", mark: false }),
  } as any);
  expect(await Tools.night(tools, "Think the day over.")).toBe(null);
  const agent = Tools.working(tools)[0];
  expect(agent.role).toEqual({ $: "night" });
  // at work, but neither the master nor the user is shown it
  expect(Tools.seen(tools)).toEqual([]);
  expect(Tools.at_work(tools).text).toBe("Agents at work now: none.\n\n");
  expect(await Tools.tell(tools, agent.name, "oi")).toBe("No agent " + agent.name + " to tell.");
  // its call: night.txt, then the view, the context and its log
  expect(asks.length).toBe(1);
  expect(asks[0].system).toStartWith("You are Elumem");
  expect(asks[0].system).toContain("It is night where the user is");
  expect(asks[0].searches).toBe(0);
  expect(asks[0].server).toEndWith("/" + agent.name);
  const text = asks[0].blocks.map((b: any) => b.text).join("");
  expect(text).toEndWith("Now: Sunday, 2026-12-06 04:00 (America/Sao_Paulo)\n\n0|note: night reflection\n\n1|user: Think the day over.");
  // its tools: the view's, the profile, the notes, a follow-up, the list
  const names = (who: string) => Tools.list(tools, who).map((s) => s.name);
  expect(names(agent.name)).toEqual(["zoom", "date", "profile", "self", "remind", "reminders", "offer", "todo", "done", "morning"]);
  expect(names("main")).toEqual(["zoom", "date", "spawn", "tell", "profile", "self", "remind", "reminders", "unremind", "page", "pages", "event", "alarm", "offer", "todo", "done"]);
  const signal = new AbortController().signal;
  expect(await Tools.call(tools, agent.name, "self", { section: "pensamentos", text: "Perguntar da entrevista (msg 12)." }, signal, "1")).toMatchObject({ fail: false });
  expect(Profile.load(dir, "self")).toEqual({ pensamentos: "Perguntar da entrevista (msg 12)." });
  // whatever it asks, what it schedules is its own
  const when = Clock.text({ ...Clock.wall(Date.now() + 864e5, ZONE), h: 19, min: 0 });
  const made = await Tools.call(tools, agent.name, "remind", { when, text: "Perguntar como foi", mode: "say", every: "day" }, signal, "2");
  expect(made.fail).toBe(false);
  expect(made.text).toContain(" · once · your own · Perguntar como foi");
  const [own] = Remind.list(cloud, u);
  expect(own).toMatchObject({ own: true, mode: "wake", every: "" });
  // it cancels nothing: unremind is not a tool of its
  expect(await Tools.call(tools, agent.name, "unremind", { id: own.id }, signal, "3")).toMatchObject({ fail: true });
  expect(Remind.list(cloud, u).length).toBe(1);
  // the master's are the user's unless it says so
  const mode = await Tools.call(tools, "main", "remind", { when, text: "Ligar para o João" }, signal, "4");
  expect(mode.text).toContain(" · once · say · Ligar para o João");
  // it ends: reported to the server, and taken back from its log as what it is
  feeds[0].end({ ok: true, text: "Anotei a entrevista.", left: [] });
  await Bun.sleep(10);
  expect(reports).toEqual([agent.name]);
  expect(Tools.working(tools)).toEqual([]);
  tools.agents.delete(agent.name);
  expect(Tools.agent(tools, agent.name)?.role).toEqual({ $: "night" });
  expect(await Tools.tell(tools, agent.name, "oi")).toBe("No agent " + agent.name + " to tell.");
  AskAI.ask = ask;
  Tools.close(tools);
  Memory.stop(mem);
});

// a server's chat, in a process of its own (Server.ts runs as it loads):
// a quiet user's night runs nothing; once they wrote it runs, unseen, and
// leaves no message; the same night runs once. Then Elumem's own
// follow-ups come due: they wake it while the user answers, and the one
// after IGNORED unanswered ends unsaid
const CHAT = `
const at = (file) => import(${JSON.stringify(import.meta.dir)} + "/" + file);
const { Chat, Main } = await at("Server.ts");
const { AskAI } = await at("AskAI.ts");
const { Cloud } = await at("Cloud.ts");
const { Access } = await at("Access.ts");
const { Clock, ZONE } = await at("Clock.ts");
const { Disk } = await at("Disk.ts");
const { Memory } = await at("Memory.ts");
const { Night } = await at("Night.ts");
const { Profile } = await at("Profile.ts");
const { Remind } = await at("Remind.ts");
const { Tools } = await at("Tools.ts");
Chat.cloud = Cloud.open(() => {}, () => {}, async () => null);
Main.listed.resolve();
const m = Access.create(Chat.cloud, { login: "maria", name: "Maria" });
const asks = [];
const feeds = [];
AskAI.ask = (ask, on) => {
  asks.push({ system: ask.system.slice(0, 60), text: ask.blocks.map((b) => b.text).join(""), server: ask.server });
  const [call, feed] = AskAI.tie(on, ask.bill, () => {}, () => {});
  feeds.push(feed);
  return call;
};
const chat = Chat.open({ id: m.id, name: m.login });
// kept loaded: what a chat let go opens as is Remind.test.ts's
chat.posts += 1;
await Bun.sleep(20);
await Disk.synced();
// a user who wrote nothing: looked at, nothing run
await Chat.night(m.id);
const quiet = { asks: asks.length, marked: Night.last(Chat.cloud, m.id) > 0 };
await Bun.sleep(5);
Chat.push(chat, null, "user", "Amanhã tenho entrevista às 10h.");
Profile.set(chat.mem.dir, "identidade", "Maria, padeira em Olinda.");
const night = Chat.night(m.id);
await Bun.sleep(50);
const agent = Tools.working(chat.tools)[0];
const signal = new AbortController().signal;
const during = {
  asks    : asks.length,
  role    : agent.role.$,
  shown   : Chat.state(chat).agents,
  running : Chat.running(chat),
  idle    : Chat.idle(chat),
  tools   : Tools.list(chat.tools, agent.name).map((t) => t.name),
  mine    : asks[0].server.endsWith("/" + agent.name),
};
const noted = await Tools.call(chat.tools, agent.name, "self", { section: "pensamentos", text: "Perguntar da entrevista (msg 1)." }, signal, "1");
const soon = Clock.text({ ...Clock.wall(Date.now() + 864e5, ZONE), h: 19, min: 0 });
const follow = await Tools.call(chat.tools, agent.name, "remind", { when: soon, text: "Perguntar como foi a entrevista" }, signal, "2");
const own = Remind.list(Chat.cloud, m.id).map((r) => [r.own, r.mode, r.every]);
const count = chat.mem.count;
feeds[0].end({ ok: true, text: "Anotei a entrevista.", left: [] });
await night;
await Bun.sleep(20);
const after = { asks: asks.length, count: chat.mem.count - count, working: Tools.working(chat.tools).length, work: chat.mem.work };
await Chat.night(m.id);
const again = asks.length;
// its own, due: yesterday at 9, 10 and 11, made three days ago
Remind.list(Chat.cloud, m.id).forEach((r) => Remind.cancel(Chat.cloud, m.id, r.id));
const then = Date.now() - 3 * 864e5;
const at_hour = (h) => Clock.text({ ...Clock.wall(Date.now() - 864e5, ZONE), h, min: 0 });
const made = (h) => Remind.add(Chat.cloud, m.id, { when: at_hour(h), text: "Seguir " + h, own: true }, then);
const [a, b, c] = [9, 10, 11].map(made);
for (const r of [a, b, c]) {
  await Chat.remind(r);
  await Chat.remind(r);
  await Bun.sleep(20);
}
const states = () => Chat.cloud.db.query("select state from reminders where own = 1 order by id").all().map((row) => row.state);
const ignored = { asks: asks.length, states: states() };
// they answer: the next one reaches them again
Chat.push(chat, null, "user", "Foi bem!");
await Chat.remind(made(12));
await Bun.sleep(20);
const msgs = Array.from({ length: chat.mem.count }, (_, i) => Memory.message(chat.mem, i)).map((r) => [r.kind, r.text]);
console.log(JSON.stringify({ quiet, during, noted, follow, own, after, again, ignored, states: states(), msgs: msgs.slice(1), asks, self: Profile.load(chat.mem.dir, "self") }));
process.exit(0);
`;

test("Server: a night runs once its user wrote, unseen, leaving notes and no message; its own follow-ups wake it until the user answers none", async () => {
  const dir = fs.mkdtempSync(os.tmpdir() + "/elumem-night-chat-");
  fs.writeFileSync(dir + "/chat.ts", CHAT);
  const env = { ...process.env, UNII_DIR: dir, UNII_SITE: "http://127.0.0.1" };
  const proc = Bun.spawn([process.execPath, dir + "/chat.ts"], { env, stdout: "pipe", stderr: "inherit" });
  const out = JSON.parse((await new Response(proc.stdout).text()).trim().split("\n").at(-1) ?? "{}");
  await proc.exited;
  try {
    fs.rmSync(dir, { recursive: true, force: true });
  } catch {}
  // a quiet user's night: marked, no call
  expect(out.quiet).toEqual({ asks: 0, marked: true });
  // the night at work: one call of its own, shown to no one, the chat kept
  expect(out.during).toEqual({ asks: 1, role: "night", shown: [], running: [], idle: false, tools: ["zoom", "date", "profile", "self", "remind", "reminders", "offer", "todo", "done", "morning", "recall", "day"], mine: true });
  expect(out.asks[0].system).toStartWith("You are Elumem");
  expect(out.asks[0].text).toMatch(/Now: \w+day, \d{4}-\d\d-\d\d \d\d:\d\d \(America\/Sao_Paulo\)\n\nThe user's profile \(their name in the account: Maria\):\n\n## identidade\nMaria, padeira em Olinda\.\n\nYour own notes \(yours alone: the user never sees them\) are empty\.\n\n0\|note: night reflection\n\n1\|user: Think the day over\. Now: \w+day, [\d: -]+ \(America\/Sao_Paulo\)\. You last did this on \w+day, [\d: -]+: read what was said since\.$/);
  expect(out.noted.fail).toBe(false);
  expect(out.follow.fail).toBe(false);
  expect(out.own).toEqual([[true, "wake", ""]]);
  expect(out.self).toEqual({ pensamentos: "Perguntar da entrevista (msg 1)." });
  // it ended: no message in the chat, no turn, nothing a restart resumes
  expect(out.after).toEqual({ asks: 1, count: 0, working: 0, work: [] });
  expect(out.again).toBe(1);
  // two follow-ups woke it (one turn, the second fed to it), each once; the third ended unsaid
  expect(out.ignored).toEqual({ asks: 2, states: ["off", "done", "done", "off"] });
  expect(out.asks[1].text).toContain("\n\nYour own notes (yours alone: the user never sees them):\n\n## pensamentos\nPerguntar da entrevista (msg 1).\n\n");
  expect(out.asks[1].text).toEndWith("Turn: the user's new message:\n\n[Agenda]\nSeguir 9");
  // once they answered, the next one is said
  expect(out.states).toEqual(["off", "done", "done", "off", "done"]);
  expect(out.msgs).toEqual([
    ["user", "Amanhã tenho entrevista às 10h."],
    ["note", "[Agenda]\nSeguir 9"],
    ["note", "[Agenda]\nSeguir 10"],
    ["user", "Foi bem!"],
    ["note", "[Agenda]\nSeguir 12"],
  ]);
});
