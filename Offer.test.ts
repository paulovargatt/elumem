// Offer test
// ==========
// `bun test --isolate Offer.test.ts`. What Elumem offers to do for a user
// who didn't ask (Offer.ts): one made with one or two times in the user's
// own clock, refused when it makes no sense or their app can't show it; a
// tap making the reminder, the event or the alarm, once; a no that holds;
// one the user wrote past closed, one never answered ended; what a turn
// is told of them, each outcome once; how many may wait, and the night's,
// shown in the morning and stopped while nobody answers; the clock that
// pushes those; the app's routes, each user's own; the push that carries
// the buttons; the tool, the agent's and the night's; and a server's
// turn, which closes what the user wrote past and is told each outcome.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-offer-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Clock } = await import("./Clock.ts");
const { Hands } = await import("./Hands.ts");
const { Offer } = await import("./Offer.ts");
const { Push } = await import("./Push.ts");
const { Remind } = await import("./Remind.ts");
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

// Monday 2026-12-07 12:00 in São Paulo
const NOW = Date.UTC(2026, 11, 7, 15, 0);

const HEAD = "What you offered the user to do, each shown to them with a button per time and one to say no (a tap does it, with nothing more from you):\n";

// a user whose app shows offers (seen: it asked for them), unless told not
function member(login: string, seen = true): string {
  const m = Access.create(cloud, { login });
  if ("error" in m) {
    throw new Error(m.error);
  }
  if (seen) {
    Offer.seen(cloud, m.id, NOW);
  }
  return m.id;
}

// one made, or the test fails with why not
function made(user: string, x: object, src: "chat" | "night" = "chat", now = NOW) {
  const o = Offer.add(cloud, user, x, src, now);
  if (typeof o === "string") {
    throw new Error(o);
  }
  return o;
}

// a day some days from the real now, as the user's clock names it
const soon = (days: number, time = "") => Clock.text(Clock.wall(Date.now() + days * DAY, TZ)).slice(0, 10) + time;

test("an offer: one or two times in the user's clock, refused when it makes no sense", () => {
  const racao = { kind: "remind", text: "Comprar ração", when: ["2026-12-12T09:00", "2026-12-13T10:00"] };
  // an app that never asked for offers can't show one
  expect(Offer.add(cloud, member("ana-web", false), racao, "chat", NOW)).toContain("can't show an offer's buttons");
  expect(Offer.add(cloud, "guest", racao, "chat", NOW)).toBe("This account takes no offers.");
  const u = member("ana");
  expect(Offer.add(cloud, u, { ...racao, kind: "note" }, "chat", NOW)).toBe("`kind` is one of remind, event, alarm.");
  expect(Offer.add(cloud, u, { ...racao, text: "  " }, "chat", NOW)).toContain("An offer needs its `text`");
  for (const when of [[], undefined, ["2026-12-12T09:00", "2026-12-13T10:00", "2026-12-14T10:00"], ["2026-12-12T09:00", "2026-12-12T09:00"]]) {
    expect(Offer.add(cloud, u, { ...racao, when }, "chat", NOW)).toBe("`when` is a list of one or two times, the best first.");
  }
  expect(Offer.add(cloud, u, { ...racao, when: ["sábado de manhã"] }, "chat", NOW)).toContain("YYYY-MM-DDTHH:MM, like 2026-12-08T12:00.");
  expect(Offer.add(cloud, u, { ...racao, when: ["2026-12-07T11:00"] }, "chat", NOW)).toContain("That time has passed");
  expect(Offer.add(cloud, u, { ...racao, when: ["2040-01-01T10:00"] }, "chat", NOW)).toBe("That is too far from now.");
  expect(Offer.add(cloud, u, { kind: "alarm", text: "Acordar", when: ["6h"] }, "chat", NOW)).toContain("as HH:MM");
  expect(Offer.add(cloud, u, { kind: "alarm", text: "Acordar", when: ["06:30"], days: ["segunda"] }, "chat", NOW)).toContain("`days` is a list of weekdays");
  expect(Offer.add(cloud, u, { kind: "event", text: "Jantar", when: ["2026-02-30"] }, "chat", NOW)).toContain("or YYYY-MM-DD for an all-day event");

  // a reminder: before the user at once, open two days at most
  const r = made(u, racao);
  expect(r).toMatchObject({ kind: "remind", text: "Comprar ração", src: "chat", state: "open", show: NOW, pushed: NOW, until: NOW + 2 * DAY, tz: TZ, where: "", days: [] });
  expect(r.options).toEqual([
    { when: "2026-12-12T09:00", at: Date.UTC(2026, 11, 12, 12, 0), all_day: false, until: Date.UTC(2026, 11, 12, 12, 0) },
    { when: "2026-12-13T10:00", at: Date.UTC(2026, 11, 13, 13, 0), all_day: false, until: Date.UTC(2026, 11, 13, 13, 0) },
  ]);
  expect(Offer.say(r, TZ)).toBe("reminder \"Comprar ração\" at Saturday, 2026-12-12 09:00 or Sunday, 2026-12-13 10:00");
  expect(Offer.made(r)).toStartWith("Offered (#" + r.id + "): reminder \"Comprar ração\" at Saturday, 2026-12-12 09:00 or Sunday, 2026-12-13 10:00. They see it now under your reply");

  // an event, all day: its day as the calendar keeps it, with its place
  const e = made(u, { kind: "event", text: "Aniversário da Ana", when: "2026-12-20", where: " Casa  dela " });
  expect(e.options).toEqual([{ when: "2026-12-20", at: Date.UTC(2026, 11, 20), all_day: true, until: Date.UTC(2026, 11, 21, 3, 0) }]);
  expect(Offer.say(e, TZ)).toBe("event \"Aniversário da Ana\" (Casa dela) at Sunday, 2026-12-20 (all day)");

  // an alarm: the next time its hour comes; once, a tap is worth only
  // until then; repeating, while the offer is open
  const v = member("vera");
  const once = made(v, { kind: "alarm", text: "Acordar", when: ["06:30", "07:00"] });
  expect(once.options[0]).toEqual({ when: "06:30", at: Date.UTC(2026, 11, 8, 9, 30), all_day: false, until: Date.UTC(2026, 11, 8, 9, 30) });
  expect(once.until).toBe(Date.UTC(2026, 11, 8, 10, 0));
  const week = made(v, { kind: "alarm", text: "Academia", when: ["06:00"], days: ["wed", "mon", "wed"], where: "ignored" });
  expect(week).toMatchObject({ days: [1, 3], where: "", until: NOW + 2 * DAY });
  expect(Offer.say(week, TZ)).toBe("alarm \"Academia\" at 06:00, every mon, wed");
});

test("a tap makes it, once: a reminder scheduled, an event and an alarm asked of the phone", () => {
  const u = member("bia");
  const r = made(u, { kind: "remind", text: "Comprar ração", when: ["2026-12-12T09:00", "2026-12-13T10:00"] });
  expect(Offer.take(cloud, u, 9999, 0, NOW)).toBe("Essa sugestão não vale mais.");
  expect(Offer.take(cloud, member("outra"), r.id, 0, NOW)).toBe("Essa sugestão não vale mais.");
  expect(Offer.take(cloud, u, r.id, 2, NOW)).toBe("Esse horário já passou.");
  const taken = Offer.take(cloud, u, r.id, 1, NOW + HOUR);
  expect(taken).toMatchObject({ state: "taken", pick: 1, at: NOW + HOUR });
  const all = Remind.list(cloud, u);
  expect(all.length).toBe(1);
  expect(all[0]).toMatchObject({ text: "Comprar ração", at: "2026-12-13T10:00", mode: "say", own: false, every: "" });
  expect((taken as any).made).toBe("reminder #" + all[0].id);
  // a second tap makes nothing more
  expect(Offer.take(cloud, u, r.id, 0, NOW + HOUR)).toBe("Essa sugestão não vale mais.");
  expect(Remind.list(cloud, u).length).toBe(1);

  // a time that went by is no longer worth a tap; the other still is
  const two = made(u, { kind: "remind", text: "Ligar pro contador", when: ["2026-12-07T13:00", "2026-12-08T09:00"] });
  expect(Offer.take(cloud, u, two.id, 0, NOW + 2 * HOUR)).toBe("Esse horário já passou.");
  expect(Offer.take(cloud, u, two.id, 1, NOW + 2 * HOUR)).toMatchObject({ state: "taken", pick: 1 });

  // an event and an alarm are asked of the phone, as the tools ask
  const e = made(u, { kind: "event", text: "Jantar com a Ana", when: ["2026-12-10T20:00"], where: "Bistrô" });
  expect(Offer.take(cloud, u, e.id, 0, NOW)).toMatchObject({ state: "taken", made: "phone ask #1" });
  const a = made(u, { kind: "alarm", text: "Acordar", when: ["06:30"], days: ["mon"] });
  expect(Offer.take(cloud, u, a.id, 0, NOW)).toMatchObject({ state: "taken", made: "phone ask #2" });
  const start = Date.UTC(2026, 11, 10, 23, 0);
  expect(Hands.load(Hands.dir(u)).asks).toMatchObject([
    { id: 1, kind: "event", title: "Jantar com a Ana", start, end: start + HOUR, all_day: false, where: "Bistrô", state: "waiting" },
    { id: 2, kind: "alarm", hour: 6, minute: 30, label: "Acordar", days: [1], state: "waiting" },
  ]);
});

test("no holds: what was turned down isn't offered again, nor what already waits", () => {
  const u = member("caio");
  const livro = { kind: "remind", text: "Devolver o livro da Ana", when: ["2026-12-09T18:00"] };
  const o = made(u, livro);
  // the same words, whatever their case, accents and punctuation
  expect(Offer.add(cloud, u, { ...livro, kind: "event", text: "devolver o livro da ANA!" }, "chat", NOW)).toBe("You already offered this, and it waits for their tap: #" + o.id + ".");
  expect(Offer.refuse(cloud, u, o.id, NOW + MIN)).toBe(true);
  expect(Offer.refuse(cloud, u, o.id, NOW + MIN)).toBe(false);
  expect(Offer.refuse(cloud, member("alheio"), o.id, NOW + MIN)).toBe(false);
  expect(Offer.take(cloud, u, o.id, 0, NOW + MIN)).toBe("Essa sugestão não vale mais.");
  expect(Offer.get(cloud, u, o.id)).toMatchObject({ state: "refused", at: NOW + MIN });
  expect(Offer.add(cloud, u, livro, "chat", NOW + HOUR)).toBe("They turned this down not long ago: don't offer it again.");
  expect(Offer.add(cloud, u, { ...livro, text: "Devolver o livro da Aña" }, "chat", NOW + HOUR)).toBe("They turned this down not long ago: don't offer it again.");
  // a month on, it may come back
  expect(typeof Offer.add(cloud, u, { ...livro, when: ["2027-01-20T18:00"] }, "chat", NOW + 31 * DAY)).toBe("object");
});

test("what a turn is told: what waits, each outcome once, what was turned down", () => {
  const u = member("dora");
  expect(Offer.show(cloud, u, NOW, TZ)).toBe("");
  const o1 = made(u, { kind: "remind", text: "Ligar pro contador", when: ["2026-12-09T10:00"] });
  const line = (o: { id: number }, rest: string) => "- #" + o.id + " " + Offer.say(Offer.get(cloud, u, o.id)!, TZ) + ": " + rest;
  expect(Offer.show(cloud, u, NOW + MIN, TZ)).toBe(HEAD + "- #" + o1.id + " reminder \"Ligar pro contador\" at Wednesday, 2026-12-09 10:00: waiting for their tap.");
  // Elumem having read it changes nothing while it waits
  Offer.heard(cloud, u, NOW + MIN);
  expect(Offer.show(cloud, u, NOW + MIN, TZ)).toContain("waiting for their tap.");

  // the message it was made in is not one written past it; a later one is
  Offer.wrote(cloud, u, NOW - MIN);
  Offer.wrote(cloud, u, 0);
  expect(Offer.get(cloud, u, o1.id)!.state).toBe("open");
  Offer.wrote(cloud, u, NOW + 5 * MIN);
  expect(Offer.get(cloud, u, o1.id)).toMatchObject({ state: "lapsed", at: NOW + 5 * MIN });
  expect(Offer.list(cloud, u, NOW + 5 * MIN)).toEqual([]);
  expect(Offer.take(cloud, u, o1.id, 0, NOW + 5 * MIN)).toBe("Essa sugestão não vale mais.");
  expect(Offer.show(cloud, u, NOW + 6 * MIN, TZ)).toBe(HEAD + line(o1, "closed: they wrote without tapping, which is no refusal (never say they said no). If their message answers it, do it yourself (remind, event or alarm); if not, it was left unscheduled."));
  // told once
  Offer.heard(cloud, u, NOW + 6 * MIN);
  expect(Offer.show(cloud, u, NOW + 6 * MIN, TZ)).toBe("");

  // tapped, refused, never answered
  const o2 = made(u, { kind: "remind", text: "Pagar o IPVA", when: ["2026-12-09T10:00"] }, "chat", NOW + 10 * MIN);
  const o3 = made(u, { kind: "event", text: "Jantar com a Ana", when: ["2026-12-10T20:00"] }, "chat", NOW + 10 * MIN);
  const t2 = Offer.take(cloud, u, o2.id, 0, NOW + 11 * MIN) as any;
  const t3 = Offer.take(cloud, u, o3.id, 0, NOW + 11 * MIN) as any;
  const o4 = made(u, { kind: "remind", text: "Comprar ração", when: ["2026-12-09T10:00"] }, "chat", NOW + 12 * MIN);
  const o5 = made(u, { kind: "alarm", text: "Remédio", when: ["15:00"] }, "chat", NOW + 12 * MIN);
  expect(Offer.refuse(cloud, u, o4.id, NOW + 13 * MIN)).toBe(true);
  // the alarm's hour went by with no tap
  expect(Offer.list(cloud, u, NOW + 4 * HOUR)).toEqual([]);
  expect(Offer.get(cloud, u, o5.id)).toMatchObject({ state: "expired", at: Date.UTC(2026, 11, 7, 18, 0) });
  expect(Offer.show(cloud, u, NOW + 4 * HOUR, TZ)).toBe(HEAD + [
    line(o2, "they tapped Wednesday, 2026-12-09 10:00: it is scheduled (" + t2.made + ")."),
    line(o3, "they tapped Thursday, 2026-12-10 20:00: it was asked of their phone (" + t3.made + "), which says how it went."),
    line(o4, "they said no. Don't offer it again."),
    line(o5, "closed: they never answered."),
  ].join("\n") + "\n\nTurned down lately, not to be offered again: \"Comprar ração\".");
  Offer.heard(cloud, u, NOW + 4 * HOUR);
  // what was turned down stays said, for a month
  expect(Offer.show(cloud, u, NOW + 5 * HOUR, TZ)).toBe("Turned down lately, not to be offered again: \"Comprar ração\".");
  expect(Offer.show(cloud, u, NOW + 31 * DAY, TZ)).toBe("");
  expect(Offer.show(cloud, "guest", NOW, TZ)).toBe("");
});

test("how many: two waiting and six a day from the chat; the night's in the morning, two a night, none while nobody answers", () => {
  const u = member("eva");
  const at = (n: number) => ({ kind: "remind", text: "Coisa " + n, when: ["2026-12-09T10:00"] });
  const a = made(u, at(1));
  const b = made(u, at(2));
  expect(Offer.add(cloud, u, at(3), "chat", NOW)).toBe("Two offers of yours already wait for their tap: no more until they answer one.");
  Offer.refuse(cloud, u, a.id, NOW);
  Offer.refuse(cloud, u, b.id, NOW);
  for (let n = 3; n <= 6; n++) {
    Offer.refuse(cloud, u, made(u, at(n)).id, NOW);
  }
  expect(Offer.add(cloud, u, at(7), "chat", NOW + HOUR)).toContain("enough offers for a day");
  expect(typeof Offer.add(cloud, u, at(7), "chat", NOW + DAY + MIN)).toBe("object");

  // the night's: Tuesday 03:30, seen at 09:00, so its times come after
  const NIGHT = Date.UTC(2026, 11, 8, 6, 30);
  const MORNING = Date.UTC(2026, 11, 8, 12, 0);
  const f = member("fabi");
  expect(Offer.add(cloud, f, { kind: "remind", text: "Cedo demais", when: ["2026-12-08T08:00"] }, "night", NIGHT)).toContain("comes before they see the offer (Tuesday, 2026-12-08 09:00)");
  const n1 = made(f, { kind: "remind", text: "Comprar ração", when: ["2026-12-08T18:00"] }, "night", NIGHT);
  expect(n1).toMatchObject({ src: "night", show: MORNING, pushed: null, until: Date.UTC(2026, 11, 8, 21, 0) });
  expect(Offer.made(n1)).toContain("They see it at Tuesday, 2026-12-08 09:00, on their phone");
  // not before the user until then, and no message of theirs closes it before
  expect(Offer.list(cloud, f, NIGHT)).toEqual([]);
  expect(Offer.show(cloud, f, NIGHT, TZ)).toContain(": they will see it at Tuesday, 2026-12-08 09:00.");
  Offer.wrote(cloud, f, NIGHT + HOUR);
  expect(Offer.list(cloud, f, MORNING).map((o) => o.id)).toEqual([n1.id]);
  // an alarm offered at night rings the day after they see it
  const n2 = made(f, { kind: "alarm", text: "Acordar", when: ["06:30"] }, "night", NIGHT);
  expect(n2.options[0].at).toBe(Date.UTC(2026, 11, 9, 9, 30));
  expect(Offer.add(cloud, f, { kind: "remind", text: "Terceira", when: ["2026-12-08T19:00"] }, "night", NIGHT)).toBe("You already left 2 offers tonight, the most.");
  // one after 09:00 is for the next morning
  expect(made(member("gabi"), { kind: "remind", text: "Tarde", when: ["2026-12-10T10:00"] }, "night", MORNING + MIN).show).toBe(MORNING + DAY);

  // two of the night's that nobody answered end them, until an answer
  const g = member("gil");
  const night = (d: number) => NIGHT + d * DAY;
  const evening = (d: number) => ["2026-12-" + String(8 + d).padStart(2, "0") + "T18:00"];
  made(g, { kind: "remind", text: "Primeira", when: evening(0) }, "night", night(0));
  made(g, { kind: "remind", text: "Segunda", when: evening(1) }, "night", night(1));
  expect(Offer.add(cloud, g, { kind: "remind", text: "Terceira", when: evening(2) }, "night", night(2))).toContain("They left your last offers unanswered");
  const asked = made(g, { kind: "remind", text: "Pedida na conversa", when: evening(2) }, "chat", night(2) + 6 * HOUR);
  expect(Offer.take(cloud, g, asked.id, 0, night(2) + 6 * HOUR + MIN)).toMatchObject({ state: "taken" });
  expect(typeof Offer.add(cloud, g, { kind: "remind", text: "Terceira", when: evening(3) }, "night", night(3))).toBe("object");
});

test("the clock pushes the night's when its hour comes, once", async () => {
  const u = member("hugo");
  // made a day and a few hours ago, in the user's night or not: its
  // morning has come, and its time is still ahead
  const o = made(u, { kind: "remind", text: "Comprar ração", when: [soon(1, "T12:00")] }, "night", Date.now() - 30 * HOUR);
  expect(o.show).toBeLessThanOrEqual(Date.now());
  expect(o.pushed).toBeNull();
  const later = made(member("iris"), { kind: "remind", text: "Depois", when: [soon(3, "T12:00")] }, "night", Date.now());
  const pushed: number[] = [];
  const stop = Offer.start(cloud, (user) => user === u || user === later.user, 10, (x) => { pushed.push(x.id); });
  await Bun.sleep(80);
  stop();
  expect(pushed).toEqual([o.id]);
  expect(Offer.get(cloud, u, o.id)!.pushed).toBeGreaterThan(0);
  expect(Offer.get(cloud, later.user, later.id)!.pushed).toBeNull();
  // nobody's shard: left for the process whose it is
  const other = made(member("joca"), { kind: "remind", text: "De outro", when: [soon(1, "T12:00")] }, "night", Date.now() - 30 * HOUR);
  const stop2 = Offer.start(cloud, () => false, 10, (x) => { pushed.push(x.id); });
  await Bun.sleep(50);
  stop2();
  expect(pushed).toEqual([o.id]);
  expect(Offer.get(cloud, other.user, other.id)!.pushed).toBeNull();
});

test("the push carries the offer's times, so the phone shows its buttons", () => {
  const more = { oid: "7", kind: "remind", opts: "[{\"n\":0,\"at\":1}]", where: "", days: "", until: "2" };
  const data = Push.message("t", "Sugestão de lembrete", "Comprar ração", "data", "offer", more) as any;
  expect(data.message.data).toMatchObject({ type: "offer", title: "Sugestão de lembrete", body: "Comprar ração", ...more });
  expect(data.message.notification).toBeUndefined();
  expect(data.message.android).toEqual({ priority: "HIGH", ttl: "86400s" });
  const shown = Push.message("t", "Sugestão de lembrete", "Comprar ração", "notification", "offer", more) as any;
  expect(shown.message.android.notification).toEqual({ channel_id: "reminders", tag: "elumem-offer-7", click_action: "OPEN_CHAT" });
});

test("Offer.http: a session's own offers, listed by GET, tapped and refused by POST", async () => {
  const id = member("ivo", false);
  const user = { id, name: "ivo" } as any;
  const other = { id: member("joao"), name: "joao" } as any;
  const get = (path = "/api/offers", method = "GET") => new Request("http://127.0.0.1" + path, { method });
  const post = (path: string, body: unknown, type = "application/json") => new Request("http://127.0.0.1/api/offers/" + path, { method: "POST", headers: { "content-type": type }, body: JSON.stringify(body) });
  expect(await Offer.http(cloud, get(), null)).toBeNull();
  expect(await Offer.http(cloud, get("/api/offersx"), user)).toBeNull();
  expect(await Offer.http(cloud, get("/api/offers", "DELETE"), user)).toBeNull();
  expect(await Offer.http(cloud, post("take", { id: 1 }, "text/plain"), user)).toBeNull();
  // asking for them is what tells the app can show them
  expect(Offer.app(cloud, id)).toBe(false);
  const none = await Offer.http(cloud, get(), user);
  expect(none!.headers.get("cache-control")).toBe("no-store");
  expect(await none!.json()).toEqual({ offers: [] });
  expect(Offer.app(cloud, id)).toBe(true);

  const now = Date.now();
  const r = made(id, { kind: "remind", text: "Comprar ração", when: [soon(1, "T09:00"), soon(2, "T10:00")] }, "chat", now);
  const a = made(id, { kind: "alarm", text: "Acordar", when: ["06:30"], days: ["mon"] }, "chat", now);
  const first = Clock.utc(Clock.parse(soon(1, "T09:00"))!, TZ);
  const second = Clock.utc(Clock.parse(soon(2, "T10:00"))!, TZ);
  expect(await (await Offer.http(cloud, get(), user))!.json()).toEqual({ offers: [
    { id: r.id, kind: "remind", text: "Comprar ração", where: "", days: [], until: r.until, options: [{ n: 0, at: first, all_day: false }, { n: 1, at: second, all_day: false }] },
    { id: a.id, kind: "alarm", text: "Acordar", where: "", days: [1], until: a.until, options: [{ n: 0, hour: 6, minute: 30 }] },
  ] });
  // another user's are their own
  expect(await (await Offer.http(cloud, get(), other))!.json()).toEqual({ offers: [] });
  const stolen = await Offer.http(cloud, post("take", { id: r.id, pick: 0 }), other);
  expect(stolen!.status).toBe(409);
  expect(await stolen!.json()).toEqual({ error: "Essa sugestão não vale mais." });
  expect((await Offer.http(cloud, post("refuse", { id: r.id }), other))!.status).toBe(409);

  const taken = await Offer.http(cloud, post("take", { id: r.id, pick: 1 }), user);
  expect(await taken!.json()).toEqual({ ok: true, kind: "remind" });
  expect(Remind.list(cloud, id).map((x) => x.due)).toEqual([second]);
  expect((await Offer.http(cloud, post("take", { id: r.id, pick: 1 }), user))!.status).toBe(409);
  expect(await (await Offer.http(cloud, post("refuse", { id: a.id }), user))!.json()).toEqual({ ok: true });
  expect((await Offer.http(cloud, post("refuse", { id: a.id }), user))!.status).toBe(409);
  expect((await Offer.http(cloud, post("take", null), user))!.status).toBe(400);
  expect(await (await Offer.http(cloud, get(), user))!.json()).toEqual({ offers: [] });
});

test("Skills: offer is the agent's, before the user at once, and the night's, for the morning", async () => {
  const id = member("rita");
  const skill = Skills.of(cloud, id, DIR + "/users/" + id);
  expect(skill.specs.map((s: any) => s.name)).toContain("offer");
  expect(skill.night.map((s: any) => s.name)).toContain("offer");
  expect(await skill.call("offer", { kind: "remind", text: "Sem hora" }, false)).toEqual({ text: "`when` is a list of one or two times, the best first.", fail: true });
  const now = await skill.call("offer", { kind: "remind", text: "Comprar ração", when: [soon(1, "T09:00")] }, false);
  expect(now.fail).toBe(false);
  expect(now.text).toStartWith("Offered (#");
  expect(now.text).toContain("They see it now under your reply");
  const night = await skill.call("offer", { kind: "event", text: "Jantar com a Ana", when: [soon(3, "T20:00")], where: "Bistrô" }, true);
  expect(night.fail).toBe(false);
  expect(night.text).toContain("event \"Jantar com a Ana\" (Bistrô) at ");
  expect(night.text).toContain("They see it at ");
  const mine = cloud.db.query("select src from offers where user = ? order by id").all(Number(id)) as { src: string }[];
  expect(mine.map((o) => o.src)).toEqual(["chat", "night"]);
});

// a server's chat, in a process of its own (Server.ts runs as it loads):
// two offers made, one tapped; then the user writes, and the turn that
// answers them is told of both
const CHAT = `
const at = (file) => import(${JSON.stringify(import.meta.dir)} + "/" + file);
const { Chat, Main } = await at("Server.ts");
const { AskAI } = await at("AskAI.ts");
const { Cloud } = await at("Cloud.ts");
const { Access } = await at("Access.ts");
const { Clock, ZONE } = await at("Clock.ts");
const { Disk } = await at("Disk.ts");
const { Offer } = await at("Offer.ts");
Chat.cloud = Cloud.open(() => {}, () => {}, async () => null);
Main.listed.resolve();
const m = Access.create(Chat.cloud, { login: "maria", name: "Maria" });
const asks = [];
AskAI.ask = (ask, on) => {
  asks.push(ask.blocks.map((b) => b.text).join(""));
  return AskAI.tie(on, ask.bill, () => {}, () => {})[0];
};
const chat = Chat.open({ id: m.id, name: m.login });
chat.posts += 1;
await Bun.sleep(20);
await Disk.synced();
Offer.seen(Chat.cloud, m.id);
const then = Date.now() - 10 * 60e3;
const day = (n) => Clock.text(Clock.wall(Date.now() + n * 864e5, ZONE)).slice(0, 10);
const open = Offer.add(Chat.cloud, m.id, { kind: "remind", text: "Comprar ração", when: [day(2) + "T09:00"] }, "chat", then);
const taken = Offer.add(Chat.cloud, m.id, { kind: "remind", text: "Pagar o IPVA", when: [day(3) + "T10:00"] }, "chat", then);
Offer.take(Chat.cloud, m.id, taken.id, 0, then + 1000);
const before = Offer.list(Chat.cloud, m.id).map((o) => o.text);
Chat.take(chat, Chat.push(chat, null, "user", "pode ser, mas no domingo"));
await Bun.sleep(80);
const rows = Chat.cloud.db.query("select text, state, told is not null told from offers order by id").all();
console.log(JSON.stringify({ asks, before, rows, days: [day(2), day(3)] }));
process.exit(0);
`;

test("Server: the user writing closes what they didn't tap, and the turn is told how each offer ended, once", async () => {
  const dir = fs.mkdtempSync(os.tmpdir() + "/elumem-offer-chat-");
  fs.writeFileSync(dir + "/chat.ts", CHAT);
  const env = { ...process.env, UNII_DIR: dir, UNII_SITE: "http://127.0.0.1" };
  const proc = Bun.spawn([process.execPath, dir + "/chat.ts"], { env, stdout: "pipe", stderr: "inherit" });
  const out = JSON.parse((await new Response(proc.stdout).text()).trim().split("\n").at(-1) ?? "{}");
  await proc.exited;
  try {
    fs.rmSync(dir, { recursive: true, force: true });
  } catch {}
  expect(out.before).toEqual(["Comprar ração"]);
  expect(out.asks.length).toBe(1);
  expect(out.asks[0]).toContain(HEAD + "- #1 reminder \"Comprar ração\" at ");
  expect(out.asks[0]).toContain(out.days[0] + " 09:00: closed: they wrote without tapping, which is no refusal (never say they said no). If their message answers it, do it yourself (remind, event or alarm); if not, it was left unscheduled.\n- #2 reminder \"Pagar o IPVA\" at ");
  expect(out.asks[0]).toContain(out.days[1] + " 10:00: it is scheduled (reminder #1).\n\nYour own notes ");
  expect(out.asks[0]).toEndWith("Turn: the user's new message:\n\npode ser, mas no domingo");
  // closed, and neither told again
  expect(out.rows).toEqual([{ text: "Comprar ração", state: "lapsed", told: 1 }, { text: "Pagar o IPVA", state: "taken", told: 1 }]);
});
