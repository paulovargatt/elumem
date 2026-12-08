// Remind test
// ===========
// `bun test --isolate Remind.test.ts`. What the agent gained beside the
// chat: the time where its user is (Clock.ts: wall times through zones
// and their DST), the profile that doesn't fade (Profile.ts: sections
// set, removed, capped), reminders (Remind.ts: made in the user's zone,
// listed, cancelled, claimed once, repeating through short months and
// weekends, a blocked user's held, the clock that hands them out; one
// said kept as a firing, pushed again until a phone shows it, shown
// first by the phone's own alarm, put off; the app's list of them) and
// the tools that reach them (Skills.ts, through Tools.ts: listed for the
// master with no device's tools while none is open). A reminder's push
// is its own type (Push.ts message).

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-remind-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Clock, ZONE } = await import("./Clock.ts");
const { Profile } = await import("./Profile.ts");
const { Disk } = await import("./Disk.ts");
const { Remind } = await import("./Remind.ts");
const { Skills } = await import("./Skills.ts");
const { Push } = await import("./Push.ts");
const { Tools } = await import("./Tools.ts");
const { Memory } = await import("./Memory.ts");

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

// 2026-12-06 12:00 in São Paulo (UTC-3)
const NOON = Date.UTC(2026, 11, 6, 15, 0);

test("Clock: wall times through zones, DST and bad input", () => {
  expect(ZONE).toBe("America/Sao_Paulo");
  expect(Clock.wall(NOON, ZONE)).toEqual({ y: 2026, m: 12, d: 6, h: 12, min: 0 });
  expect(Clock.utc({ y: 2026, m: 12, d: 6, h: 12, min: 0 }, ZONE)).toBe(NOON);
  expect(Clock.now(NOON, ZONE)).toBe("Sunday, 2026-12-06 12:00");
  // midnight is hour 0, never 24
  expect(Clock.wall(Date.UTC(2026, 11, 7, 3, 0), ZONE)).toEqual({ y: 2026, m: 12, d: 7, h: 0, min: 0 });
  // a zone with DST: New York is UTC-5 in January, UTC-4 in July
  expect(Clock.utc({ y: 2026, m: 1, d: 15, h: 9, min: 30 }, "America/New_York")).toBe(Date.UTC(2026, 0, 15, 14, 30));
  expect(Clock.utc({ y: 2026, m: 7, d: 15, h: 9, min: 30 }, "America/New_York")).toBe(Date.UTC(2026, 6, 15, 13, 30));
  // every hour of a year comes back as it went, DST days too
  for (let ms = Date.UTC(2026, 0, 1); ms < Date.UTC(2027, 0, 1); ms += 36e5 * 7) {
    expect(Clock.utc(Clock.wall(ms, "Europe/Lisbon"), "Europe/Lisbon")).toBe(ms - (ms % 6e4));
  }
  expect(Clock.parse("2026-12-07T09:00")).toEqual({ y: 2026, m: 12, d: 7, h: 9, min: 0 });
  expect(Clock.parse("2026-12-07 09:00:00")).toEqual({ y: 2026, m: 12, d: 7, h: 9, min: 0 });
  for (const bad of ["", "amanhã", "2026-02-30T09:00", "2026-12-07T24:00", "2026-12-07T09:60", "2026-12-07", "07/12/2026 09:00"]) {
    expect(Clock.parse(bad)).toBeNull();
  }
  expect(Clock.text({ y: 2026, m: 3, d: 5, h: 7, min: 4 })).toBe("2026-03-05T07:04");
  expect([Clock.days(2026, 2), Clock.days(2028, 2), Clock.days(2026, 12)]).toEqual([28, 29, 31]);
  expect([Clock.valid("America/Sao_Paulo"), Clock.valid("Europe/Lisbon"), Clock.valid("Mars/Olympus"), Clock.valid(""), Clock.valid("x".repeat(100))]).toEqual([true, true, false, false, false]);
});

test("Profile: sections set, rewritten, removed, capped; shown with the account's name", async () => {
  const dir = DIR + "/users/p1";
  // each write flushed before the next: off Linux a flush holds the file
  // open (Disk.fsync), and Windows moves nothing onto an open file
  const profile_set = async (section: string, text: string) => {
    const out = Profile.set(dir, section, text);
    await Disk.synced();
    return out;
  };
  expect(Profile.load(dir)).toEqual({});
  expect(Profile.show(Profile.load(dir))).toBe("The user's profile is empty: you don't know them yet.");
  expect(Profile.show({}, "Maria")).toBe("The user's profile is empty (their name in the account: Maria): you don't know them yet.");
  expect(await profile_set(" Identidade ", "Maria, 34, padeira em Recife.")).toMatchObject({ fail: false });
  expect(await profile_set("pessoas", "João: sócio.\nAna: filha, 6 anos.")).toMatchObject({ fail: false });
  expect(Profile.load(dir)).toEqual({ identidade: "Maria, 34, padeira em Recife.", pessoas: "João: sócio.\nAna: filha, 6 anos." });
  // a section holds its whole text: set again, it is replaced, in place
  await profile_set("identidade", "Maria, 35, padeira em Olinda.");
  expect(Profile.show(Profile.load(dir), "Maria")).toBe("The user's profile (their name in the account: Maria):\n\n## identidade\nMaria, 35, padeira em Olinda.\n\n## pessoas\nJoão: sócio.\nAna: filha, 6 anos.");
  // empty removes; removing none is no failure
  expect(await profile_set("pessoas", "  ")).toEqual({ text: "Removed section pessoas.", fail: false });
  expect(await profile_set("pessoas", "")).toEqual({ text: "No section pessoas to remove.", fail: false });
  expect(Object.keys(Profile.load(dir))).toEqual(["identidade"]);
  // refused: a bad name, a section too long, too many sections, the whole too big
  expect(await profile_set("../etc", "x")).toMatchObject({ fail: true });
  expect(await profile_set("", "x")).toMatchObject({ fail: true });
  expect(await profile_set("saúde", "x".repeat(1501))).toMatchObject({ fail: true });
  for (let k = 0; k < 3; k++) {
    expect(await profile_set("longa " + k, "y".repeat(1500))).toMatchObject({ fail: false });
  }
  expect((await profile_set("longa 3", "y".repeat(1500))).text).toMatch(/over its 6000/);
  for (let k = 0; k < 12; k++) {
    expect(await profile_set("curta " + k, "z")).toMatchObject({ fail: false });
  }
  expect((await profile_set("mais uma", "z")).text).toMatch(/Too many sections/);
  expect(Object.keys(Profile.load(dir)).length).toBe(16);
  // a file that isn't a profile reads as none
  fs.writeFileSync(dir + "/profile.json", "[1, 2");
  expect(Profile.load(dir)).toEqual({});
});

test("Remind: made in the user's zone, listed, cancelled; refused with why", () => {
  const u = member("ana");
  const made = Remind.add(cloud, u, { when: "2026-12-07T09:00", text: " Ligar para o João " }, NOON);
  if (typeof made === "string") {
    throw new Error(made);
  }
  expect(made).toMatchObject({ user: u, due: Date.UTC(2026, 11, 7, 12, 0), at: "2026-12-07T09:00", tz: ZONE, day: 7, every: "", mode: "say", text: "Ligar para o João" });
  expect(Remind.show(made)).toBe("#" + made.id + " · Monday, 2026-12-07 09:00 · once · say · Ligar para o João");
  const later = Remind.add(cloud, u, { when: "2026-12-06T18:30", text: "Perguntar como foi", mode: "wake", every: "week" }, NOON) as any;
  expect(Remind.list(cloud, u).map((r) => r.id)).toEqual([later.id, made.id]);
  expect(Remind.list(cloud, member("outra"))).toEqual([]);
  // another user can't cancel it; its own can, once
  expect(Remind.cancel(cloud, member("bia"), made.id)).toBe(false);
  expect(Remind.cancel(cloud, u, made.id)).toBe(true);
  expect(Remind.cancel(cloud, u, made.id)).toBe(false);
  expect(Remind.list(cloud, u).map((r) => r.id)).toEqual([later.id]);
  // refused
  expect(Remind.add(cloud, u, { when: "amanhã às 9", text: "x" }, NOON)).toMatch(/YYYY-MM-DDTHH:MM, like 2026-12-06T13:00/);
  expect(Remind.add(cloud, u, { when: "2026-12-06T11:59", text: "x" }, NOON)).toBe("That time has passed: for the user it is now Sunday, 2026-12-06 12:00.");
  expect(Remind.add(cloud, u, { when: "2040-01-01T09:00", text: "x" }, NOON)).toMatch(/Too far/);
  expect(Remind.add(cloud, u, { when: "2026-12-07T09:00", text: "  " }, NOON)).toMatch(/needs its text/);
  expect(Remind.add(cloud, u, { when: "2026-12-07T09:00", text: "x".repeat(1001) }, NOON)).toMatch(/Too long/);
  expect(Remind.add(cloud, u, { when: "2026-12-07T09:00", text: "x", every: "hour" }, NOON)).toMatch(/No every hour/);
  expect(Remind.add(cloud, u, { when: "2026-12-07T09:00", text: "x", mode: "shout" }, NOON)).toMatch(/No mode shout/);
  expect(Remind.add(cloud, "u1", { when: "2026-12-07T09:00", text: "x" }, NOON)).toMatch(/no reminders/);
  // a hundred pending at most
  const many = member("muitos");
  for (let k = 0; k < 100; k++) {
    expect(typeof Remind.add(cloud, many, { when: "2026-12-08T10:00", text: "n" + k }, NOON)).toBe("object");
  }
  expect(Remind.add(cloud, many, { when: "2026-12-08T10:00", text: "demais" }, NOON)).toMatch(/100 reminders pending/);
});

test("Remind: the user's zone is what their app told, if Intl knows it", () => {
  const u = member("lis");
  expect(Remind.zone(cloud, u)).toBe(ZONE);
  Remind.zone_set(cloud, u, "Not/AZone");
  Remind.zone_set(cloud, u, "");
  expect(Remind.zone(cloud, u)).toBe(ZONE);
  Remind.zone_set(cloud, u, "Europe/Lisbon");
  expect(Remind.zone(cloud, u)).toBe("Europe/Lisbon");
  // 09:00 in Lisbon in December is 09:00 UTC
  const made = Remind.add(cloud, u, { when: "2026-12-07T09:00", text: "café" }, NOON) as any;
  expect([made.tz, made.due]).toEqual(["Europe/Lisbon", Date.UTC(2026, 11, 7, 9, 0)]);
  expect(Remind.zone(cloud, "u1")).toBe(ZONE);
  // the account gone, its reminders and zone go
  cloud.db.query("delete from users where id = ?").run(Number(u));
  expect(cloud.db.query("select count(*) n from reminders where user = ?").get(Number(u))).toEqual({ n: 0 });
  expect(cloud.db.query("select count(*) n from zones where user = ?").get(Number(u))).toEqual({ n: 0 });
});

test("Remind.next: days, weekdays past the weekend, weeks, months' ends, leap years", () => {
  const at = (text: string) => Clock.parse(text)!;
  const next = (text: string, every: any, day: number) => Clock.text(Remind.next(at(text), every, day));
  expect(next("2026-12-31T08:00", "day", 31)).toBe("2027-01-01T08:00");
  expect(next("2026-12-07T08:00", "week", 7)).toBe("2026-12-14T08:00");
  // 2026-12-10 is a Thursday
  expect(next("2026-12-10T08:00", "weekday", 10)).toBe("2026-12-11T08:00");
  expect(next("2026-12-11T08:00", "weekday", 11)).toBe("2026-12-14T08:00");
  expect(next("2026-12-12T08:00", "weekday", 12)).toBe("2026-12-14T08:00");
  expect(next("2026-12-13T08:00", "weekday", 13)).toBe("2026-12-14T08:00");
  // the 31st falls on a month's last day, and is the 31st again after
  expect(next("2027-01-31T08:00", "month", 31)).toBe("2027-02-28T08:00");
  expect(next("2027-02-28T08:00", "month", 31)).toBe("2027-03-31T08:00");
  expect(next("2026-12-15T08:00", "month", 15)).toBe("2027-01-15T08:00");
  expect(next("2028-02-29T08:00", "year", 29)).toBe("2029-02-28T08:00");
  expect(next("2031-02-28T08:00", "year", 29)).toBe("2032-02-29T08:00");
});

test("Remind: due ones are claimed once; one that repeats moves past now; a blocked user's wait", () => {
  const u = member("caio");
  const once = Remind.add(cloud, u, { when: "2026-12-06T12:10", text: "uma vez" }, NOON) as any;
  const daily = Remind.add(cloud, u, { when: "2026-12-06T12:20", text: "todo dia", every: "day" }, NOON) as any;
  const mine = (user: string) => user === u;
  expect(Remind.due(cloud, NOON, mine)).toEqual([]);
  const at = NOON + 30 * 60e3;
  expect(Remind.due(cloud, at, mine).map((r) => r.id)).toEqual([once.id, daily.id]);
  expect(Remind.due(cloud, at, () => false)).toEqual([]);
  // claimed once: the second finds it taken
  expect(Remind.claim(cloud, once, at)).toBe(true);
  expect(Remind.claim(cloud, once, at)).toBe(false);
  expect(Remind.get(cloud, once.id)).toBeNull();
  // the daily one, found three days late, fires once and is next due tomorrow
  const late = NOON + 3 * 864e5;
  expect(Remind.claim(cloud, daily, late)).toBe(true);
  expect(Remind.claim(cloud, daily, late)).toBe(false);
  expect(Remind.get(cloud, daily.id)).toMatchObject({ at: "2026-12-09T12:20", due: Date.UTC(2026, 11, 9, 15, 20) });
  expect(Remind.due(cloud, late, mine)).toEqual([]);
  // one cancelled since it was read is not claimed
  const gone = Remind.add(cloud, u, { when: "2026-12-06T12:10", text: "cancelado" }, NOON) as any;
  Remind.cancel(cloud, u, gone.id);
  expect(Remind.claim(cloud, gone, at)).toBe(false);
  // a blocked user's stay due, unseen, till unblocked
  const b = member("dora");
  Remind.add(cloud, b, { when: "2026-12-06T12:10", text: "espera" }, NOON);
  Access.update(cloud, b, { blocked: true });
  expect(Remind.due(cloud, at, (user) => user === b)).toEqual([]);
  Access.update(cloud, b, { blocked: false });
  expect(Remind.due(cloud, at, (user) => user === b).length).toBe(1);
});

test("Remind.start: hands each due one to fire; a failure waits, the rest go on", async () => {
  const u = member("eva");
  const now = Date.now();
  const soon = Clock.text(Clock.wall(now + 60e3, ZONE));
  const a = Remind.add(cloud, u, { when: soon, text: "a" }, now - 120e3) as any;
  const b = Remind.add(cloud, u, { when: soon, text: "b" }, now - 120e3) as any;
  cloud.db.query("update reminders set due = ? where id in (?, ?)").run(now - 1000, a.id, b.id);
  const fired: string[] = [];
  const errors: string[] = [];
  const error = console.error;
  console.error = (line: string) => void (String(line).startsWith("remind:") ? errors.push(String(line)) : error(line));
  const stop = Remind.start(cloud, (user) => user === u, (r) => {
    fired.push(r.text);
    if (r.text === "a") {
      throw new Error("boom");
    }
    Remind.claim(cloud, { ...r, due: now - 1000 });
  }, 10);
  try {
    await Bun.sleep(100);
  } finally {
    stop();
    console.error = error;
  }
  // "a" failed once and waits (not tried every tick); "b" fired once, claimed
  expect(fired).toEqual(["a", "b"]);
  expect(errors.length).toBe(1);
  expect(errors[0]).toContain("remind: #" + a.id + " failed");
});

// a reminder of `login`'s said as it is: made, come due and claimed
function said(user: string, text: string, minute: number): any {
  const when = "2026-12-06T12:" + String(minute).padStart(2, "0");
  const r = Remind.add(cloud, user, { when, text }, NOON) as any;
  expect(Remind.claim(cloud, r, NOON + 36e5)).toBe(true);
  return r;
}
const get = (user: string) => Remind.http(cloud, new Request("http://x/api/reminders"), { id: user, name: "x" } as any);
const post = (user: string | null, path: string, body: object, type = "application/json") =>
  Remind.http(cloud, new Request("http://x/api/reminders/" + path, { method: "POST", headers: { "content-type": type }, body: JSON.stringify(body) }), user === null ? null : { id: user, name: "x" } as any);

test("Remind: one said is a firing, pushed again until a phone shows it, if its app says what it shows", async () => {
  const u = member("lia");
  const T = NOON + 36e5;
  // an app that never asked for the list: said once, never again
  const old = Remind.fired(cloud, said(u, "Tomar o remédio", 5), T);
  expect(old).toMatchObject({ user: u, text: "Tomar o remédio", tries: 1, seen: null });
  expect(Remind.unseen(cloud, T + 864e5, (user) => user === u)).toEqual([]);
  expect(Remind.app(cloud, u)).toBe(false);
  // it asks: from now on, what it doesn't show comes again
  expect((await get(u))!.status).toBe(200);
  expect(Remind.app(cloud, u)).toBe(true);
  const r = said(u, "Ligar para o João", 6);
  const f = Remind.fired(cloud, r, T);
  expect(Remind.fired(cloud, r, T + 5)).toEqual(f);
  expect(Remind.tag(f)).toEqual({ rid: String(r.id), due: String(r.due), fid: String(f.id) });
  const mine = (user: string) => user === u;
  const due = (ms: number) => Remind.unseen(cloud, T + ms, mine).map((x) => x.id);
  expect(due(119e3)).toEqual([]);
  expect(due(120e3)).toEqual([f.id]);
  expect(Remind.unseen(cloud, T + 120e3, () => false)).toEqual([]);
  // taken once, then after 10 min, then after 30, then no more
  expect(Remind.again(cloud, f, T + 120e3)).toBe(true);
  expect(Remind.again(cloud, f, T + 120e3)).toBe(false);
  expect(due(120e3 + 599e3)).toEqual([]);
  const second = Remind.unseen(cloud, T + 720e3, mine)[0];
  expect(second.tries).toBe(2);
  expect(Remind.again(cloud, second, T + 720e3)).toBe(true);
  const third = Remind.unseen(cloud, T + 720e3 + 1800e3, mine)[0];
  expect(third.tries).toBe(3);
  expect(Remind.again(cloud, third, T + 2520e3)).toBe(true);
  expect(due(864e5)).toEqual([]);
  expect(Remind.firing(cloud, u, f.id)).toMatchObject({ tries: 4, seen: null });
  // shown: by its id, the user's only; then nothing is due
  const g = Remind.fired(cloud, said(u, "Pagar o aluguel", 7), T);
  expect(Remind.seen(cloud, member("outro"), { id: g.id }, T + 1e3)).toBe(false);
  expect(Remind.seen(cloud, u, { id: g.id }, T + 1e3)).toBe(true);
  expect(Remind.seen(cloud, u, { id: g.id }, T + 9e3)).toBe(true);
  expect(Remind.firing(cloud, u, g.id)).toMatchObject({ tries: 1, seen: T + 1e3 });
  expect(due(864e5)).toEqual([]);
  expect(Remind.again(cloud, g, T + 120e3)).toBe(false);
  // a blocked user's wait
  const h = Remind.fired(cloud, said(u, "Regar as plantas", 8), T);
  cloud.db.query("update members set blocked = 1 where user = ?").run(Number(u));
  expect(due(864e5)).toEqual([]);
  cloud.db.query("update members set blocked = 0 where user = ?").run(Number(u));
  expect(due(864e5)).toEqual([h.id]);
});

test("Remind.seen: a phone's own alarm may show one before the server says it, which then pushes nothing", () => {
  const u = member("mara");
  const T = NOON + 36e5;
  const when = "2026-12-06T12:30";
  const r = Remind.add(cloud, u, { when, text: "Buscar o bolo" }, NOON) as any;
  // not another time, not one to come, not another user's
  expect(Remind.seen(cloud, u, { reminder: r.id, due: r.due + 1 }, T)).toBe(false);
  expect(Remind.seen(cloud, u, { reminder: r.id, due: r.due }, r.due - 5 * 60e3)).toBe(false);
  expect(Remind.seen(cloud, member("nora"), { reminder: r.id, due: r.due }, T)).toBe(false);
  expect(Remind.seen(cloud, u, {}, T)).toBe(false);
  // the phone's clock a little ahead of the server's
  expect(Remind.seen(cloud, u, { reminder: r.id, due: r.due }, r.due - 30e3)).toBe(true);
  expect(Remind.claim(cloud, r, T)).toBe(true);
  const f = Remind.fired(cloud, r, T);
  expect(f).toMatchObject({ reminder: r.id, due: r.due, text: "Buscar o bolo", tries: 0, seen: r.due - 30e3 });
  expect(Remind.unseen(cloud, T + 864e5, (user) => user === u)).toEqual([]);
  // after it was said: by its reminder and time too
  const s = said(u, "Ligar para a mãe", 31);
  const g = Remind.fired(cloud, s, T);
  expect(Remind.seen(cloud, u, { reminder: s.id, due: s.due }, T + 2e3)).toBe(true);
  expect(Remind.firing(cloud, u, g.id)!.seen).toBe(T + 2e3);
  // never one that wakes Elumem, or its own: the phone can't say those
  const wake = Remind.add(cloud, u, { when: "2026-12-06T12:40", text: "Perguntar da reunião", mode: "wake" }, NOON) as any;
  const own = Remind.add(cloud, u, { when: "2026-12-06T12:41", text: "Seguir", own: true }, NOON) as any;
  expect(Remind.seen(cloud, u, { reminder: wake.id, due: wake.due }, T)).toBe(false);
  expect(Remind.seen(cloud, u, { reminder: own.id, due: own.due }, T)).toBe(false);
});

test("Remind: put off from its notification, it is said again; the times ahead of one that repeats", () => {
  const u = member("olga");
  const T = NOON + 36e5 + 20e3;
  const f = Remind.fired(cloud, said(u, "Tomar o remédio", 10), T);
  expect(Remind.snooze(cloud, u, f.id, 0, T)).toMatch(/1 to 10080 minutes/);
  expect(Remind.snooze(cloud, u, f.id, 1.5, T)).toMatch(/1 to 10080 minutes/);
  expect(Remind.snooze(cloud, member("pilar"), f.id, 60, T)).toBe("No such reminder.");
  const again = Remind.snooze(cloud, u, f.id, 60, T) as any;
  expect(again).toMatchObject({ text: "Tomar o remédio", every: "", mode: "say", own: false, at: "2026-12-06T14:00" });
  expect(again.due).toBe(NOON + 2 * 36e5);
  expect(Remind.firing(cloud, u, f.id)!.seen).toBe(T);
  // one that repeats: its next five times; another: its one
  expect(Remind.ahead(again)).toEqual([again.due]);
  const daily = Remind.add(cloud, u, { when: "2026-12-07T08:00", text: "Vitamina", every: "day" }, NOON) as any;
  expect(Remind.ahead(daily)).toEqual([0, 1, 2, 3, 4].map((n) => daily.due + n * 864e5));
  const monthly = Remind.add(cloud, u, { when: "2027-01-31T09:00", text: "Aluguel", every: "month" }, NOON) as any;
  expect(Remind.ahead(monthly).map((ms) => Clock.text(Clock.wall(ms, ZONE)))).toEqual(["2027-01-31T09:00", "2027-02-28T09:00", "2027-03-31T09:00", "2027-04-30T09:00", "2027-05-31T09:00"]);
});

test("Remind.http: the app's list (never Elumem's own), what no phone showed, seen, snooze, cancel", async () => {
  const u = member("quim");
  const now = Date.now();
  const at = (ms: number) => Clock.text(Clock.wall(ms, ZONE));
  const soon = Remind.add(cloud, u, { when: at(now + 2 * 864e5), text: "Dentista", every: "week" }) as any;
  const wake = Remind.add(cloud, u, { when: at(now + 3 * 864e5), text: "Perguntar da prova", mode: "wake" }) as any;
  const tomorrow = Clock.text({ ...Clock.wall(now + 864e5, ZONE), h: 10, min: 0 });
  expect(Remind.add(cloud, u, { when: tomorrow, text: "Seguir a entrevista", own: true })).toMatchObject({ own: true });
  const past = Remind.add(cloud, u, { when: at(now - 5 * 60e3), text: "Tomar o remédio" }, now - 36e5) as any;
  expect(Remind.claim(cloud, past, now)).toBe(true);
  const f = Remind.fired(cloud, past, now);
  // nobody signed in, or another path: not this file's
  expect(await Remind.http(cloud, new Request("http://x/api/reminders"), null)).toBe(null);
  expect(await Remind.http(cloud, new Request("http://x/api/remind"), { id: u, name: "x" } as any)).toBe(null);
  expect(await post(null, "seen", { id: f.id })).toBe(null);
  expect(await post(u, "seen", { id: f.id }, "text/plain")).toBe(null);
  expect(await post(u, "other", {})).toBe(null);
  const res = (await get(u))!;
  expect(res.headers.get("cache-control")).toBe("no-store");
  const list = await res.json() as any;
  expect(list.now).toBeGreaterThanOrEqual(now);
  expect(list.reminders.map((r: any) => [r.id, r.text, r.mode, r.every, r.ahead.length])).toEqual([[soon.id, "Dentista", "say", "week", 5], [wake.id, "Perguntar da prova", "wake", "", 1]]);
  expect(list.reminders[0]).toMatchObject({ due: soon.due, at: soon.at, tz: ZONE });
  expect(list.unseen).toEqual([{ id: f.id, reminder: past.id, due: past.due, text: "Tomar o remédio", at: now }]);
  // shown
  expect((await post(u, "seen", { id: 999999 }))!.status).toBe(404);
  expect(await (await post(u, "seen", { id: f.id }))!.json()).toEqual({ ok: true });
  expect((await (await get(u))!.json() as any).unseen).toEqual([]);
  // put off an hour
  expect((await post(u, "snooze", { id: f.id, minutes: 0 }))!.status).toBe(400);
  expect(await (await post(u, "snooze", { id: f.id, minutes: 0 }))!.json()).toEqual({ error: "Adie de 1 minuto a 7 dias." });
  expect((await post(u, "snooze", { id: 999999, minutes: 60 }))!.status).toBe(404);
  expect((await post(member("rita"), "snooze", { id: f.id, minutes: 60 }))!.status).toBe(404);
  const put = await (await post(u, "snooze", { id: f.id, minutes: 60 }))!.json() as any;
  expect(put).toMatchObject({ ok: true, reminder: { text: "Tomar o remédio", mode: "say", every: "" } });
  expect(put.reminder.due).toBeGreaterThan(now + 58 * 60e3);
  expect(put.reminder.due).toBeLessThanOrEqual(Date.now() + 60 * 60e3);
  // put off by what a phone's own alarm knows: the reminder and its time
  const two = await (await post(u, "snooze", { reminder: f.reminder, due: f.due, minutes: 30 }))!.json() as any;
  expect(two).toMatchObject({ ok: true, reminder: { text: "Tomar o remédio" } });
  expect((await post(u, "snooze", { reminder: f.reminder, due: f.due + 1, minutes: 30 }))!.status).toBe(404);
  expect(await (await post(u, "cancel", { id: two.reminder.id }))!.json()).toEqual({ ok: true });
  // cancelled: the user's only, once
  expect((await post(member("rui"), "cancel", { id: soon.id }))!.status).toBe(404);
  expect(await (await post(u, "cancel", { id: soon.id }))!.json()).toEqual({ ok: true });
  expect((await post(u, "cancel", { id: soon.id }))!.status).toBe(404);
  expect((await (await get(u))!.json() as any).reminders.map((r: any) => r.id)).toEqual([put.reminder.id, wake.id]);
});

test("Remind.start: a firing no phone showed is pushed again, once each time it is due", async () => {
  const u = member("sara");
  await get(u);
  const f = Remind.fired(cloud, said(u, "Fechar a loja", 20), Date.now() - 3 * 60e3);
  const pushed: any[] = [];
  const stop = Remind.start(cloud, (user) => user === u, () => {}, 5, (x) => pushed.push(x));
  await Bun.sleep(60);
  stop();
  expect(pushed.map((x) => [x.id, x.text, x.tries])).toEqual([[f.id, "Fechar a loja", 1]]);
  expect(Remind.firing(cloud, u, f.id)!.tries).toBe(2);
});

test("Skills: the agent's tools keep the profile and the reminders", () => {
  const u = member("gil");
  const dir = DIR + "/users/" + u;
  const skill = Skills.of(cloud, u, dir);
  expect(skill.specs.map((s) => s.name)).toEqual(["profile", "self", "remind", "reminders", "unremind", "page", "pages", "event", "alarm", "offer", "todo", "done"]);
  expect(skill.call("profile", { section: "como falar", text: "Direto, sem rodeios." })).toMatchObject({ fail: false });
  expect(Profile.load(dir)).toEqual({ "como falar": "Direto, sem rodeios." });
  expect(skill.call("reminders", {})).toEqual({ text: "No reminders pending.", fail: false });
  const when = Clock.text(Clock.wall(Date.now() + 864e5, ZONE));
  const made = skill.call("remind", { when, text: "Pagar o aluguel", every: "month" }) as any;
  expect(made.fail).toBe(false);
  expect(made.text).toMatch(/^Scheduled #\d+ · \w+, \d{4}-\d\d-\d\d \d\d:\d\d · every month · say · Pagar o aluguel \(America\/Sao_Paulo\)\. No phone of theirs takes notifications now/);
  const id = Number(/#(\d+)/.exec(made.text)![1]);
  expect((skill.call("reminders", {}) as any).text).toContain("#" + id + " · ");
  expect(skill.call("remind", { when: "ontem", text: "x" })).toMatchObject({ fail: true });
  expect(skill.call("unremind", { id })).toEqual({ text: "Cancelled #" + id + ".", fail: false });
  expect(skill.call("unremind", { id })).toEqual({ text: "No reminder #" + id + " pending.", fail: true });
  expect(skill.call("unremind", {})).toMatchObject({ fail: true });
});

test("Tools: the master lists its skills, and a device's tools only while one is open", async () => {
  const dir = DIR + "/users/tools";
  fs.mkdirSync(dir, { recursive: true });
  const mem = Memory.load(dir, () => ({}) as any);
  const hooks: any = { push: () => {}, on: () => {}, report: () => {}, change: () => {}, pick: () => ({}), halt: () => new AbortController().signal };
  const plain = Tools.serve(mem, hooks);
  const names = (t: any, who = "main", all = false) => Tools.list(t, who, all).map((s) => s.name);
  expect(names(plain)).toEqual(["zoom", "date", "spawn", "tell"]);
  expect(names(plain, "main", true)).toEqual(["zoom", "date", "spawn", "tell", "shell", "read", "write", "edit", "computer"]);
  Tools.close(plain);
  const tools = Tools.serve(mem, { ...hooks, skills: Skills.of(cloud, member("hugo"), dir) });
  expect(names(tools)).toEqual(["zoom", "date", "spawn", "tell", "profile", "self", "remind", "reminders", "unremind", "page", "pages", "event", "alarm", "offer", "todo", "done"]);
  // a call by its name reaches the skill, the master's only
  const signal = new AbortController().signal;
  expect(await Tools.call(tools, "main", "profile", { section: "gostos", text: "Café sem açúcar." }, signal, "1")).toMatchObject({ fail: false });
  expect(Profile.load(dir)).toEqual({ gostos: "Café sem açúcar." });
  // a device open: its tools are listed again
  Tools.attach(tools, "tab", "mac", "who", { send: () => {}, live: () => true, computer: false, work: "~/work" });
  expect(names(tools)).toEqual(["zoom", "date", "spawn", "tell", "profile", "self", "remind", "reminders", "unremind", "page", "pages", "event", "alarm", "offer", "todo", "done", "shell", "read", "write", "edit", "computer"]);
  Tools.close(tools);
  Memory.stop(mem);
});

test("Push.message: a reminder is its own type, uncollapsed, on its own channel", () => {
  const reply = Push.message("t", "Elumem", "oi", "data") as any;
  expect(reply.message.data).toMatchObject({ type: "reply", title: "Elumem", body: "oi" });
  expect(reply.message.android).toEqual({ priority: "HIGH", ttl: "86400s", collapse_key: "elumem" });
  const data = Push.message("t", "Lembrete", "Ligar para o João", "data", "reminder") as any;
  expect(data.message.data).toMatchObject({ type: "reminder", title: "Lembrete", body: "Ligar para o João" });
  expect(data.message.android).toEqual({ priority: "HIGH", ttl: "86400s" });
  expect(data.message.notification).toBeUndefined();
  const shown = Push.message("t", "Lembrete", "Ligar para o João", "notification", "reminder") as any;
  expect(shown.message.notification).toEqual({ title: "Lembrete", body: "Ligar para o João" });
  expect(shown.message.android.notification).toEqual({ channel_id: "reminders", tag: "elumem-reminder-" + shown.message.data.at, click_action: "OPEN_CHAT" });
  expect(shown.message.android.collapse_key).toBeUndefined();
  // a firing's: its reminder and time are its tag, so one pushed again replaces itself
  const more = { rid: "7", due: "1796569200000", fid: "3" };
  const fired = Push.message("t", "Lembrete", "Ligar para o João", "notification", "reminder", more) as any;
  expect(fired.message.data).toMatchObject({ type: "reminder", body: "Ligar para o João", ...more });
  expect(fired.message.android.notification.tag).toBe("elumem-reminder-7-1796569200000");
  expect((Push.message("t", "Lembrete", "x", "data", "reminder", more) as any).message.data).toMatchObject(more);
});

// a server's chat, in a process of its own (Server.ts runs as it loads):
// a new account greeted by name; a reminder due said as it is, with no
// call; another waking Elumem, whose turn is told the time, the profile
// and the reminder; each fired once
const CHAT = `
const at = (file) => import(${JSON.stringify(import.meta.dir)} + "/" + file);
const { Chat, Main } = await at("Server.ts");
const { AskAI } = await at("AskAI.ts");
const { Cloud } = await at("Cloud.ts");
const { Access } = await at("Access.ts");
const { Clock, ZONE } = await at("Clock.ts");
const { Disk } = await at("Disk.ts");
const { Memory } = await at("Memory.ts");
const { Profile } = await at("Profile.ts");
const { Brief } = await at("Brief.ts");
const { Remind } = await at("Remind.ts");
Chat.cloud = Cloud.open(() => {}, () => {}, async () => null);
Main.listed.resolve();
const m = Access.create(Chat.cloud, { login: "maria", name: "Maria" });
const asks = [];
AskAI.ask = (ask, on) => {
  asks.push(ask.blocks.map((b) => b.text).join(""));
  return AskAI.tie(on, ask.bill, () => {}, () => {})[0];
};
const first = Chat.open({ id: m.id, name: m.login });
// on Linux the chat rests and is let go, so each reminder opens it anew,
// as one due with its user away does; elsewhere it is kept loaded: a
// flush holds view.json open (Disk.fsync), and Windows moves nothing
// onto an open file, so no chat opens twice there
first.posts += process.platform === "linux" ? 0 : 1;
await Bun.sleep(20);
await Disk.synced();
Profile.set(first.mem.dir, "identidade", "Maria, padeira em Olinda.");
Brief.set(first.mem.dir, "Dona da padaria Pão Quente, cliente do admin.");
const then = Date.now() - 10 * 60e3;
const when = Clock.text(Clock.wall(then + 5 * 60e3, ZONE));
const say = Remind.add(Chat.cloud, m.id, { when, text: "Ligar para o João" }, then);
const wake = Remind.add(Chat.cloud, m.id, { when, text: "Perguntar como foi a reunião", mode: "wake" }, then);
const due = Remind.due(Chat.cloud, Date.now()).map((r) => r.id);
await Chat.remind(say);
await Chat.remind(say);
await Bun.sleep(20);
await Disk.synced();
const said = asks.length;
await Chat.remind(wake);
await Chat.remind(wake);
await Bun.sleep(50);
const chat = Chat.chats.get(m.id);
const msgs = Array.from({ length: chat.mem.count }, (_, i) => Memory.message(chat.mem, i)).map((r) => [r.kind, r.text]);
const firings = Chat.cloud.db.query("select reminder, text, tries, seen from firings").all();
const names = ["Maria Clara Souza", "Dr. João Silva", "Bia", "A", "Wolfeschlegelsteinhausenbergerdorff Senior"].map((n) => Chat.first(n));
console.log(JSON.stringify({ due: due.length, said, msgs, asks, left: Remind.list(Chat.cloud, m.id).length, busy: chat.busy, firings, say: say.id, names, greet: Chat.hello(Chat.first("Maria Clara Souza")).text.slice(0, 12) }));
process.exit(0);
`;

test("Server: a hello by name; a reminder due is said with no call, or wakes a turn told the time and the profile", async () => {
  const dir = fs.mkdtempSync(os.tmpdir() + "/elumem-remind-chat-");
  fs.writeFileSync(dir + "/chat.ts", CHAT);
  const env = { ...process.env, UNII_DIR: dir, UNII_SITE: "http://127.0.0.1" };
  const proc = Bun.spawn([process.execPath, dir + "/chat.ts"], { env, stdout: "pipe", stderr: "inherit" });
  const out = JSON.parse((await new Response(proc.stdout).text()).trim().split("\n").at(-1) ?? "{}");
  await proc.exited;
  try {
    fs.rmSync(dir, { recursive: true, force: true });
  } catch {}
  expect(out.due).toBe(2);
  // the hello, then the reminder said as it is, once, with no call
  expect(out.said).toBe(0);
  expect(out.msgs[0][0]).toBe("unii");
  expect(out.msgs[0][1]).toStartWith("Olá, Maria! Eu sou o **Elumem**");
  // greeted by the first name, as the app's welcome is
  expect(out.greet).toBe("Olá, Maria! ");
  expect(out.names).toEqual(["Maria", "Dr. João Silva", "Bia", "A", ""]);
  expect(out.msgs[1]).toEqual(["unii", "⏰ Lembrete: Ligar para o João"]);
  // the other woke Elumem, once: a note, and a turn on it
  expect(out.msgs.slice(2)).toEqual([["note", "[Agenda]\nPerguntar como foi a reunião"]]);
  expect(out.asks.length).toBe(1);
  expect(out.asks[0]).toMatch(/Now: \w+day, \d{4}-\d\d-\d\d \d\d:\d\d \(America\/Sao_Paulo\)\n\nThe user's profile \(their name in the account: Maria\):\n\n## identidade\nMaria, padeira em Olinda\.\n\nFrom the admin who runs this Elumem, about this user \([^)]+\):\n\nDona da padaria Pão Quente, cliente do admin\.\n\nYour own notes /);
  expect(out.asks[0]).not.toContain("Devices open now");
  expect(out.asks[0]).toEndWith("Turn: the user's new message:\n\n[Agenda]\nPerguntar como foi a reunião");
  expect(out.busy).toBe(true);
  expect(out.left).toBe(0);
  // the one said is a firing, pushed once; the one that woke Elumem is none
  expect(out.firings).toEqual([{ reminder: out.say, text: "Ligar para o João", tries: 1, seen: null }]);
});
