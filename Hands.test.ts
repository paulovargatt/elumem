// Hands test
// ==========
// `bun test --isolate Hands.test.ts`. What Elumem asks a user's phone to
// do (Hands.ts): an event and an alarm asked in the user's own time,
// refused when they make no sense; the queue the app takes from and
// answers; an ask the app never took going late; what the tool says of
// an outcome that came in time and what a later turn is told of one that
// didn't; the app's routes, each user's own; the push that only tells
// the app to look; and the two tools, the agent's and never the night's.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-hands-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Clock } = await import("./Clock.ts");
const { Hands, WAIT } = await import("./Hands.ts");
const { Push } = await import("./Push.ts");
const { Skills } = await import("./Skills.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);

afterAll(() => {
  cloud.db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const TZ = "America/Sao_Paulo";
const HOUR = 36e5;
const DAY = 864e5;

// Monday 2026-12-07 12:00 in São Paulo
const NOW = Date.UTC(2026, 11, 7, 15, 0);

// a day some days from the real now, as the user's clock names it (what
// waits is told from the real now: the tool's wait has no other clock),
// and an ask as it is said
const soon = (days: number, time = "") => Clock.text(Clock.wall(Date.now() + days * DAY, TZ)).slice(0, 10) + time;
const said = (dir: string, id: number) => Hands.say(Hands.load(dir).asks.find((a) => a.id === id)!, TZ);

const HEAD = "What you asked of the user's phone (their app does it when it is open and can):\n";

test("an event: asked in the user's time, a date alone all day, refused when it makes no sense", () => {
  const dir = DIR + "/users/1";
  expect(Hands.event(dir, { start: "2026-12-10T15:00" }, TZ, NOW)).toBe("An event needs a `title`.");
  expect(Hands.event(dir, { title: "Dentista", start: "quinta às 15h" }, TZ, NOW)).toContain("`start` is the user's local time");
  expect(Hands.event(dir, { title: "Dentista", start: "2026-02-30" }, TZ, NOW)).toContain("`start` is the user's local time");
  expect(Hands.event(dir, { title: "Dentista", start: "2026-12-10T15:00", end: "2026-12-10T14:00" }, TZ, NOW)).toContain("`end` takes the same form");
  expect(Hands.event(dir, { title: "Dentista", start: "2026-12-10T15:00", end: "2026-12-10" }, TZ, NOW)).toContain("`end` takes the same form");
  expect(Hands.event(dir, { title: "Férias", start: "2026-12-12", end: "2026-12-11" }, TZ, NOW)).toContain("`end` takes the same form");
  expect(Hands.event(dir, { title: "Longe", start: "2040-01-01T10:00" }, TZ, NOW)).toBe("That is too far from now.");
  expect(fs.existsSync(dir + "/hands.json")).toBe(false);
  // an hour when no end is said; São Paulo is UTC-3
  const a = Hands.event(dir, { title: "  Dentista\n", start: "2026-12-10T15:00", where: "Clínica Sorriso", notes: "Levar os exames.\n\n\n\nChegar  10 min antes." }, TZ, NOW) as any;
  expect(a).toEqual({ id: 1, asked: NOW, until: NOW + DAY, state: "waiting", note: "", at: 0, told: false, kind: "event", title: "Dentista", start: Date.UTC(2026, 11, 10, 18, 0), end: Date.UTC(2026, 11, 10, 19, 0), all_day: false, where: "Clínica Sorriso", notes: "Levar os exames.\n\nChegar 10 min antes." });
  expect(Hands.say(a, TZ)).toBe("event Thursday, 2026-12-10 15:00 to 16:00: Dentista (Clínica Sorriso)");
  // all day: UTC midnights of the first day and of the day after the last
  const b = Hands.event(dir, { title: "Férias", start: "2026-12-12", end: "2026-12-14" }, TZ, NOW) as any;
  expect([b.id, b.all_day, b.start, b.end]).toEqual([2, true, Date.UTC(2026, 11, 12), Date.UTC(2026, 11, 15)]);
  expect(Hands.say(b, TZ)).toBe("event Saturday, 2026-12-12 to Monday, 2026-12-14, all day: Férias");
  const c = Hands.event(dir, { title: "Aniversário da Ana", start: "2026-12-08" }, TZ, NOW) as any;
  expect([c.start, c.end]).toEqual([Date.UTC(2026, 11, 8), Date.UTC(2026, 11, 9)]);
  // something already past is still an event to write down
  expect(typeof Hands.event(dir, { title: "Consulta de ontem", start: "2026-12-06T09:00", end: "2026-12-06T09:30" }, TZ, NOW)).toBe("object");
  // no more than ten wait at once
  for (let i = 0; i < 6; i++) {
    expect(typeof Hands.event(dir, { title: "E" + i, start: "2026-12-20T10:00" }, TZ, NOW)).toBe("object");
  }
  expect(Hands.event(dir, { title: "Demais", start: "2026-12-20T10:00" }, TZ, NOW)).toContain("already has 10 things waiting");
});

test("an alarm: the phone's own hour, weekdays it repeats on, the phone's to set until it next rings", () => {
  const dir = DIR + "/users/2";
  expect(Hands.alarm(dir, { time: "6h30" }, TZ, NOW)).toContain("`time` is the hour the alarm rings");
  expect(Hands.alarm(dir, { time: "24:00" }, TZ, NOW)).toContain("`time` is the hour the alarm rings");
  expect(Hands.alarm(dir, { time: "06:30", days: "mon" }, TZ, NOW)).toContain("`days` is a list of weekdays");
  expect(Hands.alarm(dir, { time: "06:30", days: ["segunda"] }, TZ, NOW)).toContain("`days` is a list of weekdays");
  // 06:30 is past today (it is noon): it rings tomorrow morning
  const a = Hands.alarm(dir, { time: "06:30", label: "Acordar" }, TZ, NOW) as any;
  expect(a).toMatchObject({ id: 1, kind: "alarm", hour: 6, minute: 30, label: "Acordar", days: [], until: Date.UTC(2026, 11, 8, 9, 30) });
  expect(Hands.say(a, TZ)).toBe("alarm 06:30 \"Acordar\"");
  // 18:00 still comes today
  expect((Hands.alarm(dir, { time: "18:00" }, TZ, NOW) as any).until).toBe(Date.UTC(2026, 11, 7, 21, 0));
  const c = Hands.alarm(dir, { time: "07:00", days: ["wed", "Monday", "mon"] }, TZ, NOW) as any;
  expect([c.days, c.until]).toEqual([[1, 3], NOW + DAY]);
  expect(Hands.say(c, TZ)).toBe("alarm 07:00, every mon, wed");
});

test("the queue: the app takes what waits and answers; what it never took goes late", () => {
  const dir = DIR + "/users/3";
  expect(Hands.load(dir)).toEqual({ next: 1, seen: 0, asks: [] });
  expect(Hands.show(Hands.load(dir), NOW, TZ)).toBe("");
  const e = Hands.event(dir, { title: "Dentista", start: "2026-12-10T15:00" }, TZ, NOW) as any;
  const a = Hands.alarm(dir, { time: "18:00", label: "Remédio" }, TZ, NOW) as any;
  expect(Hands.show(Hands.load(dir), NOW, TZ)).toBe(HEAD + "- #1 event Thursday, 2026-12-10 15:00 to 16:00: Dentista: still waiting for their app.\n- #2 alarm 18:00 \"Remédio\": still waiting for their app.");
  // the app looks: both, and that it looked is kept
  expect(Hands.take(dir, NOW + 1000).map((x) => x.id)).toEqual([1, 2]);
  expect(Hands.load(dir).seen).toBe(NOW + 1000);
  // it did one and couldn't do the other
  expect(Hands.done(dir, e.id, true, "  in their calendar\n\"Pessoal\" ", NOW + 2000)).toBe(true);
  expect(Hands.done(dir, 99, true, "", NOW + 2000)).toBe(false);
  expect(Hands.take(dir, NOW + 3000).map((x) => x.id)).toEqual([2]);
  // an answer said twice changes nothing
  expect(Hands.done(dir, e.id, false, "again", NOW + 4000)).toBe(true);
  expect(Hands.load(dir).asks[0]).toMatchObject({ state: "done", note: "in their calendar \"Pessoal\"", at: NOW + 2000 });
  expect(Hands.show(Hands.load(dir), NOW + 5000, TZ)).toBe(HEAD + "- #1 event Thursday, 2026-12-10 15:00 to 16:00: Dentista: done (in their calendar \"Pessoal\").\n- #2 alarm 18:00 \"Remédio\": still waiting for their app.");
  // 18:00 came and the app never set the alarm: not handed out any more, and said so for a day
  const after = Date.UTC(2026, 11, 7, 21, 0) + 1000;
  expect(Hands.take(dir, after)).toEqual([]);
  expect(Hands.show(Hands.load(dir), after, TZ)).toBe(HEAD + "- #1 event Thursday, 2026-12-10 15:00 to 16:00: Dentista: done (in their calendar \"Pessoal\").\n- #2 alarm 18:00 \"Remédio\": not done, their app didn't take it in time.");
  expect(Hands.done(dir, a.id, false, "the user didn't allow it", after)).toBe(true);
  expect(Hands.show(Hands.load(dir), NOW + 2 * DAY, TZ)).toBe("");
  // a file that isn't one: nothing asked
  fs.writeFileSync(dir + "/hands.json", "{not json");
  expect(Hands.load(dir)).toEqual({ next: 1, seen: 0, asks: [] });
});

test("the tool's answer: the outcome when the phone says it in time, else that it waits; never told twice", async () => {
  const dir = DIR + "/users/4";
  // no app has ever looked: nothing to wait for
  const first = Hands.event(dir, { title: "Dentista", start: soon(3, "T15:00") }, TZ) as any;
  const began = Date.now();
  const told = await Hands.wait(dir, first.id, TZ, 5000, 10);
  expect(Date.now() - began).toBeLessThan(1000);
  expect(told.fail).toBe(false);
  expect(said(dir, 1)).toEndWith(" 15:00 to 16:00: Dentista");
  expect(told.text).toContain("Asked of their phone (#1): " + said(dir, 1) + ". Not done yet: their app does it when it is open, and");
  expect(told.text).toContain("Their app has never looked for things to do");
  // the app looks and answers while the tool waits
  expect(Hands.take(dir).length).toBe(1);
  const second = Hands.alarm(dir, { time: "06:30", label: "Acordar" }, TZ) as any;
  setTimeout(() => Hands.done(dir, second.id, true, ""), 60);
  expect(await Hands.wait(dir, second.id, TZ, 5000, 10)).toEqual({ text: "Done on their phone: alarm 06:30 \"Acordar\".", fail: false });
  // refused on the phone
  const third = Hands.event(dir, { title: "Reunião", start: soon(4, "T10:00") }, TZ) as any;
  setTimeout(() => Hands.done(dir, third.id, false, "the user didn't allow the calendar"), 30);
  expect(await Hands.wait(dir, third.id, TZ, 5000, 10)).toEqual({ text: "Not done: the user didn't allow the calendar. Asked: " + said(dir, 3) + ".", fail: true });
  // not in time: it waits, in front for an alarm, with no word about an old app
  const fourth = Hands.alarm(dir, { time: "07:00" }, TZ) as any;
  const waits = await Hands.wait(dir, fourth.id, TZ, 40, 10);
  expect(waits.text).toContain("their app does it when it is open, in front, and");
  expect(waits.text).not.toContain("never looked");
  expect((await Hands.wait(dir, 99, TZ, 0, 10)).fail).toBe(true);
  // a later turn is told what still waits and what the tool didn't give: not #2 nor #3
  Hands.done(dir, first.id, true, "in their calendar \"Casa\"");
  const shown = Hands.show(Hands.load(dir), Date.now(), TZ);
  expect(shown).toBe(HEAD + "- #1 " + said(dir, 1) + ": done (in their calendar \"Casa\").\n- #4 alarm 07:00: still waiting for their app.");
});

test("Hands.http: a session's own queue, taken by GET and answered by POST", async () => {
  const user = { id: "7", name: "maria" } as any;
  const get = (path = "/api/hands", method = "GET") => new Request("http://127.0.0.1" + path, { method });
  const post = (body: unknown, type = "application/json") => new Request("http://127.0.0.1/api/hands/done", { method: "POST", headers: { "content-type": type }, body: JSON.stringify(body) });
  expect(await Hands.http(get(), null)).toBeNull();
  expect(await Hands.http(get("/api/handsx"), user)).toBeNull();
  expect(await Hands.http(get("/api/hands", "DELETE"), user)).toBeNull();
  expect(await Hands.http(post({ id: 1, ok: true }, "text/plain"), user)).toBeNull();
  const none = await Hands.http(get(), user);
  expect(none!.headers.get("cache-control")).toBe("no-store");
  expect(await none!.json()).toEqual({ hands: [] });
  expect(Hands.load(Hands.dir("7")).seen).toBeGreaterThan(0);
  Hands.event(Hands.dir("7"), { title: "Dentista", start: soon(3, "T15:00"), where: "Clínica" }, TZ, Date.now());
  const start = Clock.utc(Clock.parse(soon(3, "T15:00"))!, TZ);
  Hands.alarm(Hands.dir("7"), { time: "06:30", label: "Acordar", days: ["mon"] }, TZ, Date.now());
  // only what the phone needs to do it
  expect(await (await Hands.http(get(), user))!.json()).toEqual({ hands: [
    { id: 1, kind: "event", title: "Dentista", start, end: start + HOUR, all_day: false, where: "Clínica", notes: "" },
    { id: 2, kind: "alarm", hour: 6, minute: 30, label: "Acordar", days: [1] },
  ] });
  // another user's queue is their own
  expect(await (await Hands.http(get(), { id: "8", name: "joao" } as any))!.json()).toEqual({ hands: [] });
  const bad = await Hands.http(post({ id: 5, ok: true }), user);
  expect(bad!.status).toBe(400);
  expect(await (await Hands.http(post({ id: 1, ok: true }), { id: "8", name: "joao" } as any))!.status).toBe(400);
  expect(await (await Hands.http(post({ id: 1, ok: true, note: "in their calendar \"Pessoal\"" }), user))!.json()).toEqual({ ok: true });
  expect(await (await Hands.http(get(), user))!.json()).toMatchObject({ hands: [{ id: 2 }] });
  expect(Hands.load(Hands.dir("7")).asks[0]).toMatchObject({ state: "done", note: "in their calendar \"Pessoal\"" });
});

test("the push that tells the app to look shows nothing, whatever the style", () => {
  for (const style of ["data", "notification"] as const) {
    const m = Push.message("t".repeat(120), "Elumem", "", style, "hands") as any;
    expect(Object.keys(m.message).sort()).toEqual(["android", "data", "token"]);
    expect(Object.keys(m.message.data).sort()).toEqual(["at", "type"]);
    expect(m.message.data.type).toBe("hands");
    expect(m.message.android.notification).toBeUndefined();
  }
});

test("Skills: event and alarm ask the phone, in the user's zone; the night has neither", async () => {
  const m = Access.create(cloud, { login: "rita" }) as any;
  const dir = DIR + "/users/rita";
  const skill = Skills.of(cloud, m.id, dir);
  expect(skill.specs.map((s: any) => s.name)).toContain("event");
  expect(skill.specs.map((s: any) => s.name)).toContain("alarm");
  expect(skill.night.map((s: any) => s.name).filter((n: string) => n === "event" || n === "alarm")).toEqual([]);
  const ms = WAIT.ms;
  WAIT.ms = 400;
  WAIT.every = 10;
  try {
    expect(await skill.call("event", { title: "Dentista" }, false)).toMatchObject({ fail: true });
    expect(await skill.call("alarm", { time: "x" }, false)).toMatchObject({ fail: true });
    // nobody's app has looked yet: asked, and said so at once
    const asked = await skill.call("event", { title: "Dentista", start: soon(3, "T15:00") }, false);
    expect(asked.fail).toBe(false);
    expect(asked.text).toContain("Asked of their phone (#1): " + said(dir, 1) + ".");
    // the app is there: it takes the ask and answers while the tool waits
    const look = () => {
      for (const a of Hands.take(dir)) {
        Hands.done(dir, a.id, true, a.kind === "event" ? "in their calendar \"Pessoal\"" : "");
      }
    };
    look();
    const phone = setInterval(look, 20);
    try {
      expect(await skill.call("event", { title: "Reunião", start: soon(4), end: soon(5) }, false)).toEqual({ text: "Done on their phone: " + said(dir, 2) + " (in their calendar \"Pessoal\").", fail: false });
      expect(await skill.call("alarm", { time: "06:30", label: "Acordar", days: ["sat", "sun"] }, false)).toEqual({ text: "Done on their phone: alarm 06:30 \"Acordar\", every sun, sat.", fail: false });
    } finally {
      clearInterval(phone);
    }
    // #1 was done too, after its tool had answered: a later turn is told
    expect(said(dir, 2)).toEndWith(", all day: Reunião");
    expect(Hands.show(Hands.load(dir), Date.now(), TZ)).toBe(HEAD + "- #1 " + said(dir, 1) + ": done (in their calendar \"Pessoal\").");
  } finally {
    WAIT.ms = ms;
    WAIT.every = 250;
  }
});
