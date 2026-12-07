// Morning test
// ============
// `bun test --isolate Morning.test.ts`. The message the night's reflection
// may leave for a user's morning (Morning.ts): left for 08:00 of the
// user's own clock, written again or taken back the same night; the
// brakes whatever the model judges (four a week, none after two the user
// answered nothing to, until they write); one whose user wrote first not
// sent, and the turn told so once; the clock that says each once, and
// drops what its hour left behind; what a night reads of its last ones;
// the tool, the night's alone; and a server's chat: said as a message of
// Elumem's with no call, the pending list in a turn's message, the
// night's tools.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-morning-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Morning } = await import("./Morning.ts");
const { Skills } = await import("./Skills.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);

afterAll(() => {
  cloud.db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const TZ = "America/Sao_Paulo";
const MIN = 6e4;
const HOUR = 36e5;
const DAY = 864e5;

// Monday 2026-12-07 04:00 in São Paulo: a night at work; and its 08:00
const NIGHT = Date.UTC(2026, 11, 7, 7, 0);
const EIGHT = Date.UTC(2026, 11, 7, 11, 0);

function member(login: string): string {
  const m = Access.create(cloud, { login });
  if ("error" in m) {
    throw new Error(m.error);
  }
  return m.id;
}

const states = (user: string) => (cloud.db.query("select state from mornings where user = ? order by id").all(Number(user)) as { state: string }[]).map((row) => row.state);

// night `n`'s message left, and said at its 08:00
function said(user: string, n: number, text = "Bom dia " + n): void {
  const m = Morning.add(cloud, user, text, NIGHT + n * DAY) as any;
  expect(typeof m).toBe("object");
  expect(Morning.claim(cloud, m, EIGHT + n * DAY)).toBe(true);
}

test("a morning message: left for 08:00 of the user's clock, written again or taken back the same night", () => {
  const u = member("ana");
  expect(Morning.add(cloud, "main", "Oi", NIGHT)).toBe("This account takes no morning messages.");
  expect(Morning.add(cloud, u, undefined, NIGHT)).toBe("A morning message needs its `text`, as the user will read it.");
  expect(Morning.add(cloud, u, "  ", NIGHT)).toBe("No morning message of yours was waiting.");
  const m = Morning.add(cloud, u, "  Hoje às 14h é a reunião com o João.  \n\n  Ele ficou de trazer   o contrato. ", NIGHT) as any;
  expect(m).toMatchObject({ user: u, text: "Hoje às 14h é a reunião com o João.\nEle ficou de trazer o contrato.", due: EIGHT, state: "waiting", at: null, answered: false, created: NIGHT });
  expect(Morning.made(m, TZ)).toStartWith("Left for Monday, 2026-12-07 08:00: they get it then on their phone");
  // again the same night: the same one, with its new words
  const again = Morning.add(cloud, u, "Só isto.", NIGHT + 5 * MIN) as any;
  expect(again).toMatchObject({ id: m.id, text: "Só isto.", due: EIGHT });
  expect(states(u)).toEqual(["waiting"]);
  // taken back
  expect(Morning.add(cloud, u, "", NIGHT + 6 * MIN)).toBeNull();
  expect(Morning.made(null, TZ)).toBe("Taken back: nothing of yours reaches them in the morning.");
  expect(states(u)).toEqual([]);
  // one written past 08:00 is for the next day's; a long one is cut
  const late = Morning.add(cloud, u, Array.from({ length: 12 }, (_, i) => "linha " + i + " " + "x".repeat(100)).join("\n"), EIGHT + HOUR) as any;
  expect(late.due).toBe(EIGHT + DAY);
  expect(Array.from(late.text).length).toBe(600);
  expect(late.text.split("\n").length).toBeLessThanOrEqual(8);
  expect(late.text).toEndWith("…");
});

test("the brakes: none after two they answered nothing to, until they write; four a week at most", () => {
  const u = member("bia");
  said(u, 0);
  said(u, 1);
  expect(Morning.add(cloud, u, "Bom dia 2", NIGHT + 2 * DAY)).toBe("They answered none of your last 2 morning messages: no more until they write to you again. Let them be.");
  // they write, after the second was said: both are answered
  Morning.wrote(cloud, u, EIGHT + DAY + HOUR);
  said(u, 2);
  Morning.wrote(cloud, u, EIGHT + 2 * DAY + HOUR);
  said(u, 3);
  Morning.wrote(cloud, u, EIGHT + 3 * DAY + HOUR);
  expect(Morning.add(cloud, u, "Bom dia 4", NIGHT + 4 * DAY)).toBe("They already got 4 morning messages this week, the most: none tomorrow. Keep what matters in your notes.");
  // a week after the first, there is room again
  expect(typeof Morning.add(cloud, u, "Bom dia 7", NIGHT + 7 * DAY + 5 * HOUR)).toBe("object");
  // a message of theirs from before one was said answers nothing
  const v = member("caio");
  said(v, 0);
  said(v, 1);
  Morning.wrote(cloud, v, EIGHT - HOUR);
  expect(Morning.add(cloud, v, "Bom dia 2", NIGHT + 2 * DAY)).toStartWith("They answered none of your last 2");
});

test("the user wrote first: it is not sent, and the turn is told what it said, once", () => {
  const u = member("duda");
  const m = Morning.add(cloud, u, "A Maria espera o orçamento hoje.", NIGHT) as any;
  expect(Morning.show(cloud, u, NIGHT + HOUR, TZ)).toBe("");
  // a message of theirs from before the night changes nothing
  Morning.wrote(cloud, u, NIGHT - HOUR, NIGHT + HOUR);
  expect(states(u)).toEqual(["waiting"]);
  Morning.wrote(cloud, u, NIGHT + 2 * HOUR, NIGHT + 2 * HOUR);
  expect(states(u)).toEqual(["unsent"]);
  expect(Morning.due(cloud, EIGHT)).toEqual([]);
  expect(Morning.claim(cloud, m, EIGHT)).toBe(false);
  expect(Morning.show(cloud, u, NIGHT + 2 * HOUR, TZ)).toBe("You left this for their morning in your night's reflection; they wrote before its hour, so it was not sent. If part of it still matters, say it now, in this reply's own words:\nA Maria espera o orçamento hoje.");
  Morning.heard(cloud, u, NIGHT + 2 * HOUR);
  expect(Morning.show(cloud, u, NIGHT + 2 * HOUR, TZ)).toBe("");
  // one not sent is not one they left unanswered, nor one of the week's
  expect(typeof Morning.add(cloud, u, "Amanhã", NIGHT + DAY)).toBe("object");
});

test("the clock: said once when its hour comes, dropped when its hour is long past", async () => {
  const u = member("edu");
  const m = Morning.add(cloud, u, "Bom dia", NIGHT) as any;
  const mine = (list: any[]) => list.filter((x) => x.user === u).map((x) => x.id);
  expect(mine(Morning.due(cloud, EIGHT - MIN))).toEqual([]);
  expect(mine(Morning.due(cloud, EIGHT))).toEqual([m.id]);
  expect(mine(Morning.due(cloud, EIGHT, (user) => user !== u))).toEqual([]);
  // a blocked user gets none
  cloud.db.query("update members set blocked = 1 where user = ?").run(Number(u));
  expect(mine(Morning.due(cloud, EIGHT))).toEqual([]);
  cloud.db.query("update members set blocked = 0 where user = ?").run(Number(u));
  // the server was down all morning: dropped, never said in the afternoon
  expect(mine(Morning.due(cloud, EIGHT + 3 * HOUR + MIN))).toEqual([]);
  expect(states(u)).toEqual(["dropped"]);
  expect(Morning.claim(cloud, m, EIGHT + 4 * HOUR)).toBe(false);
  // the clock itself: one due is handed over, and what claims it stops the next look
  const n = Morning.add(cloud, u, "Agora", NIGHT + DAY) as any;
  cloud.db.query("update mornings set due = ? where id = ?").run(Date.now() - 1000, n.id);
  const got: number[] = [];
  const stop = Morning.start(cloud, (user) => user === u, (x) => {
    got.push(x.id);
    Morning.claim(cloud, x);
  }, 10);
  await Bun.sleep(80);
  stop();
  expect(got).toEqual([n.id]);
  expect(states(u)).toEqual(["dropped", "said"]);
});

test("what a night reads: its last ones, and whether the user wrote after each", () => {
  const u = member("fabi");
  expect(Morning.show(cloud, u, NIGHT, TZ, true)).toBe("");
  said(u, 0, "Hoje às 14h é a reunião com o João.");
  Morning.wrote(cloud, u, EIGHT + HOUR);
  said(u, 1, "x".repeat(300));
  const shown = Morning.show(cloud, u, NIGHT + 2 * DAY, TZ, true);
  expect(shown).toStartWith("Your last morning messages (4 a week at most; they stop while the user answers none):\n- Monday, 2026-12-07 08:00 (they wrote after it): Hoje às 14h é a reunião com o João.\n- Tuesday, 2026-12-08 08:00 (no word from them since): xxx");
  expect(shown).toEndWith("x…");
  // a turn is told none of that, and a week on nor is the night
  expect(Morning.show(cloud, u, NIGHT + 2 * DAY, TZ)).toBe("");
  expect(Morning.show(cloud, u, NIGHT + 9 * DAY, TZ, true)).toBe("");
});

test("Skills: morning is the night's alone", async () => {
  const u = member("gil");
  const skill = Skills.of(cloud, u, DIR + "/users/" + u);
  expect(skill.specs.map((s: any) => s.name)).not.toContain("morning");
  expect(skill.night.map((s: any) => s.name)).toEqual(["profile", "self", "remind", "reminders", "offer", "todo", "done", "morning"]);
  expect(await skill.call("morning", { text: "Bom dia" }, false)).toEqual({ text: "No tool morning.", fail: true });
  expect(await skill.call("morning", {}, true)).toEqual({ text: "A morning message needs its `text`, as the user will read it.", fail: true });
  const left = await skill.call("morning", { text: "A Maria espera o orçamento hoje." }, true);
  expect(left.fail).toBe(false);
  expect(left.text).toMatch(/^Left for \w+day, \d{4}-\d\d-\d\d 08:00: they get it then on their phone/);
  expect(await skill.call("morning", { text: "" }, true)).toEqual({ text: "Taken back: nothing of yours reaches them in the morning.", fail: false });
  expect(states(u)).toEqual([]);
});

// a server's chat, in a process of its own (Server.ts runs as it loads):
// a morning message come due is said as a message of Elumem's, once,
// with no call; the user's answer marks it answered, and its turn is
// told their pending list; one left for a morning the user wrote before
// is not sent, and that turn is told what it said, once; and a night
// gets the list's tools and the morning's, and reads its last messages
const CHAT = `
const at = (file) => import(${JSON.stringify(import.meta.dir)} + "/" + file);
const { Chat, Main } = await at("Server.ts");
const { AskAI } = await at("AskAI.ts");
const { Cloud } = await at("Cloud.ts");
const { Access } = await at("Access.ts");
const { Disk } = await at("Disk.ts");
const { Memory } = await at("Memory.ts");
const { Morning } = await at("Morning.ts");
const { Todo } = await at("Todo.ts");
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
await Disk.synced();
const rows = () => Chat.cloud.db.query("select text, state, answered, told is not null told from mornings order by id").all();
const msgs = () => Array.from({ length: chat.mem.count }, (_, i) => Memory.message(chat.mem, i)).map((r) => [r.kind, r.text]);
const then = Date.now() - 10 * 60e3;
// left by a night, and its hour comes: said once, with no call
const one = Morning.add(Chat.cloud, m.id, "Hoje às 14h é a reunião com o João.", then);
await Chat.morning(one);
await Chat.morning(one);
await Bun.sleep(20);
await Disk.synced();
const said = { asks: asks.length, msgs: msgs().slice(1), rows: rows() };
// they answer it: the turn is told their list, and the message is answered
Todo.add(chat.mem.dir, { text: "Mandar o orçamento para a Maria", due: "2026-12-11" });
await Disk.synced();
await Bun.sleep(5);
Chat.take(chat, Chat.push(chat, null, "user", "Obrigada, já separei o contrato"));
await Bun.sleep(80);
const answered = rows();
feeds[0].end({ ok: true, text: "Boa reunião!", left: [] });
await Bun.sleep(80);
// another night leaves one, and they write before its hour: not sent, and the turn is told, once
const two = Morning.add(Chat.cloud, m.id, "A Maria espera o orçamento hoje.", Date.now());
await Bun.sleep(5);
Chat.take(chat, Chat.push(chat, null, "user", "Bom dia, acordei cedo"));
await Bun.sleep(80);
await Chat.morning(two);
const unsent = { rows: rows(), count: chat.mem.count };
feeds[1].end({ ok: true, text: "Bom dia! A Maria espera o orçamento hoje.", left: [] });
await Bun.sleep(80);
Chat.take(chat, Chat.push(chat, null, "user", "Ok"));
await Bun.sleep(80);
feeds[2].end({ ok: true, text: "Certo.", left: [] });
await Bun.sleep(80);
// a night: its tools, and its last morning messages in what it reads
const night = Chat.night(m.id);
await Bun.sleep(50);
const agent = Tools.working(chat.tools)[0];
const tools = Tools.list(chat.tools, agent.name).map((t) => t.name);
feeds[3].end({ ok: true, text: "Nada a guardar.", left: [] });
await night;
console.log(JSON.stringify({ said, answered, unsent, asks, tools }));
process.exit(0);
`;

test("Server: a morning message is said with no call; a turn is told the pending list, and one not sent, once; the night's tools", async () => {
  const dir = fs.mkdtempSync(os.tmpdir() + "/elumem-morning-chat-");
  fs.writeFileSync(dir + "/chat.ts", CHAT);
  const env = { ...process.env, UNII_DIR: dir, UNII_SITE: "http://127.0.0.1" };
  const proc = Bun.spawn([process.execPath, dir + "/chat.ts"], { env, stdout: "pipe", stderr: "inherit" });
  const out = JSON.parse((await new Response(proc.stdout).text()).trim().split("\n").at(-1) ?? "{}");
  await proc.exited;
  try {
    fs.rmSync(dir, { recursive: true, force: true });
  } catch {}
  // said once, as Elumem's, with no call
  expect(out.said).toEqual({ asks: 0, msgs: [["unii", "Hoje às 14h é a reunião com o João."]], rows: [{ text: "Hoje às 14h é a reunião com o João.", state: "said", answered: 0, told: 0 }] });
  // their answer: the message is answered, and the turn reads their list
  expect(out.answered[0]).toMatchObject({ state: "said", answered: 1 });
  expect(out.asks[0]).toMatch(/\n\nThe user's pending list: [^\n]+\n- #1 "Mandar o orçamento para a Maria", due by 2026-12-11 \(since \d{4}-\d\d-\d\d\)\n\nYour own notes /);
  expect(out.asks[0]).not.toContain("You left this for their morning");
  expect(out.asks[0]).toEndWith("Turn: the user's new message:\n\nObrigada, já separei o contrato");
  // they wrote first: not sent, nothing added to the chat by it, the turn told once
  expect(out.unsent.rows[1]).toEqual({ text: "A Maria espera o orçamento hoje.", state: "unsent", answered: 0, told: 1 });
  expect(out.asks[1]).toMatch(/\n\nYou left this for their morning in your night's reflection; [^\n]+\nA Maria espera o orçamento hoje\.\n\nYour own notes /);
  expect(out.asks[2]).not.toContain("You left this for their morning");
  // the night: the list's tools and the morning's, and what its last message was
  expect(out.tools).toEqual(["zoom", "date", "profile", "self", "remind", "reminders", "offer", "todo", "done", "morning", "recall", "day"]);
  expect(out.asks[3]).toMatch(/\n\nYour last morning messages \(4 a week at most; [^\n]+\n- \w+day, \d{4}-\d\d-\d\d \d\d:\d\d \(they wrote after it\): Hoje às 14h é a reunião com o João\.\n\nYour own notes /);
  expect(out.asks[3]).toContain("The user's pending list: ");
});
