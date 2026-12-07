// Remind
// ======
// What Elumem is to say or do later: a reminder is a text due at a time,
// once or again (every day, weekday, week, month or year), made by the
// agent with its `remind` tool (Skills.ts) and kept in cloud.db, so it
// outlives the chat's process. Its mode says what happens as it comes
// due (Server.ts Chat.remind): `say` gives the user its text as it is, a
// message of Elumem's in the chat and a push to their phones (Push.ts),
// with no model call; `wake` hands the text to Elumem as a turn of its
// own, whose reply reaches the user as any turn's does.
//
// A time is the user's wall time (Clock.ts) in their zone (`zones`: what
// their app last told, else Clock's ZONE), kept beside the instant it
// falls on, so one that repeats keeps its hour through a DST change and
// its day of the month through short months (`day`: the day first asked;
// the 31st falls on a month's last).
//
// A process looks every TICK for those due of its users' (Remind.start)
// and hands each to `fire`, which claims it (Remind.claim: one that
// repeats moves to its next time past now, so a server down for days
// fires it once, not once a day missed; another ends) before it says
// anything, in one statement on the row as read: fired once, whatever
// runs beside. One whose firing failed waits AGAIN before its next try.
// A blocked user's wait till the admin lifts the block.
//
// A reminder said as it is must reach the user, and a push alone doesn't
// promise that (no network, a token gone, a phone asleep). So each one
// said is a firing (`firings`, one per reminder and time): the app says
// when it showed it (Remind.seen), and until then the clock pushes it
// again, RETRY after RETRY (Remind.unseen, Remind.again), each push
// replacing the last on the phone (one tag: Remind.tag). The app also
// keeps the next ones itself, as alarms of the phone's own (GET
// /api/reminders: Remind.http), so one comes due on time with no network
// at all; having shown it first, it says so, and the server then pushes
// nothing. Only an app that asks for that list is pushed again (`apps`):
// an older one, which never says what it showed, would ring four times.
// From the notification the user may put one off (snooze: said again in
// some minutes).
//
// A reminder is the user's (they asked) or Elumem's own (`own`: a
// follow-up nobody asked for, as a friend makes one; the night's
// reflection schedules them too, Night.ts). Its own are held to what a
// person would bear: they wake it, once (a text of its own is a note to
// itself, never shown as it is; none repeats), by day only (QUIET), OWN
// a week at most, and none while the user answers none (IGNORED fired
// since their last message: Server.ts Chat.remind drops the next,
// Remind.drop), so a user who went quiet is left alone.

import type { Database } from "bun:sqlite";
import { Clock, ZONE, type Wall } from "./Clock.ts";
import type { User } from "./Cloud.ts";

// Types
// =====

export type Every = "" | "day" | "weekday" | "week" | "month" | "year";
export type Mode  = "say" | "wake";

// a reminder pending: when it is due (ms), that as the user's wall time
// in their zone, the day of the month first asked
export type Reminder = { id: number; user: string; due: number; at: string; tz: string; day: number; every: Every; mode: Mode; text: string; own: boolean; created: number };

// what the tool asks
export type Asked = { when: string; text: string; every?: string; mode?: string; own?: boolean };

// a reminder said: which and the time it was due, its text, when it was
// said, the pushes sent, when a phone showed it (null: none said so yet)
export type Firing = { id: number; user: string; reminder: number; due: number; text: string; at: number; tries: number; seen: number | null };

// Constants
// =========

export const EVERY: Every[] = ["", "day", "weekday", "week", "month", "year"];
export const MODES: Mode[]  = ["say", "wake"];

const DAY = 864e5;

// a user's most reminders pending; a text's most bytes; how far ahead one
// may be
const MOST = 100;
const TEXT = 1000;
const FAR  = 5 * 366 * DAY;

// Elumem's own: the most in any week; the hours of the user's day they
// may come due in (from, before); how many fired since the user's last
// message end them
const OWN     = 3;
const WEEK    = 7 * DAY;
const QUIET   = [8, 22];
export const IGNORED = 2;

// how often a process looks; the most it reads at once; how long one
// whose firing failed waits; how long one ended is kept
const TICK  = 15_000;
const BATCH = 200;
const AGAIN = 5 * 60e3;
const KEEP  = 90 * DAY;

// a firing no phone showed is pushed again after each of these, then left
// (it stays in the chat); how long one is told to the app as not shown;
// the times ahead told of a reminder that repeats; a snooze's most minutes
const RETRY  = [2 * 60e3, 10 * 60e3, 30 * 60e3];
const UNSEEN = DAY;
const AHEAD  = 5;
const SNOOZE = 7 * 24 * 60;

const DUE = `select r.* from reminders r left join members m on m.user = r.user
  where r.state = 'on' and r.due <= ? and coalesce(m.blocked, 0) = 0 order by r.due limit ?`;

const UNSHOWN = `select f.* from firings f left join members m on m.user = f.user
  where f.seen is null and f.next <= ? and coalesce(m.blocked, 0) = 0 order by f.next limit ?`;

// Remind
// ======

export namespace Remind {

  export const SCHEMA = `
create table if not exists reminders (
  id      integer primary key autoincrement,
  user    integer not null,
  due     integer not null,
  at      text    not null,
  tz      text    not null,
  day     integer not null,
  every   text    not null default '',
  mode    text    not null default 'say',
  text    text    not null,
  own     integer not null default 0,
  state   text    not null default 'on',
  created integer not null,
  fired   integer
);
create index if not exists reminders_due  on reminders (state, due);
create index if not exists reminders_user on reminders (user, state);
create table if not exists zones (user integer primary key, tz text not null);
create table if not exists firings (
  id       integer primary key autoincrement,
  user     integer not null,
  reminder integer not null,
  due      integer not null,
  text     text    not null,
  at       integer not null,
  tries    integer not null default 0,
  next     integer,
  seen     integer,
  unique (reminder, due)
);
create index if not exists firings_next on firings (next) where seen is null;
create index if not exists firings_user on firings (user, at);
create table if not exists apps (user integer primary key, at integer not null);
create trigger if not exists reminders_go after delete on users begin
  delete from reminders where user = old.id;
  delete from zones     where user = old.id;
  delete from firings   where user = old.id;
  delete from apps      where user = old.id;
end;
`;

  // Zones
  // -----

  // where the user is
  export function zone(cloud: { db: Database }, user: string): string {
    if (!/^\d+$/.test(String(user))) {
      return ZONE;
    }
    const row = cloud.db.query("select tz from zones where user = ?").get(Number(user)) as { tz: string } | null;
    return row !== null && Clock.valid(row.tz) ? row.tz : ZONE;
  }

  // as their app tells it (one Intl doesn't know is dropped); pending
  // reminders keep the zone they were made in
  export function zone_set(cloud: { db: Database }, user: string, tz: string): void {
    if (!/^\d+$/.test(String(user)) || !Clock.valid(tz) || Remind.zone(cloud, user) === tz) {
      return;
    }
    cloud.db.query("insert into zones (user, tz) values (?, ?) on conflict (user) do update set tz = excluded.tz").run(Number(user), tz);
  }

  // Reminders
  // ---------

  // a reminder made; a string: why not, for the model
  export function add(cloud: { db: Database }, user: string, x: Asked, now = Date.now()): Reminder | string {
    if (!/^\d+$/.test(String(user))) {
      return "This account takes no reminders.";
    }
    const tz = Remind.zone(cloud, user);
    const w = Clock.parse(x.when);
    const text = String(x.text ?? "").toWellFormed().trim();
    const own = x.own === true;
    const every = String(x.every ?? "") as Every;
    const mode = own ? "wake" : String(x.mode ?? "say") as Mode;
    if (w === null) {
      return "No time " + JSON.stringify(x.when ?? "") + ": `when` is the user's local time as YYYY-MM-DDTHH:MM, like " + Clock.text(Clock.wall(now + 36e5, tz)) + ".";
    }
    const due = Clock.utc(w, tz);
    if (due <= now) {
      return "That time has passed: for the user it is now " + Clock.now(now, tz) + ".";
    }
    if (due > now + FAR) {
      return "Too far ahead: five years at most.";
    }
    if (text === "" || Buffer.byteLength(text) > TEXT) {
      return text === "" ? "A reminder needs its text." : "Too long: a reminder's text holds " + TEXT + " bytes.";
    }
    if (!EVERY.includes(every) || !MODES.includes(mode)) {
      return !EVERY.includes(every) ? "No every " + every + "; one of day, weekday, week, month, year, or none." : "No mode " + mode + "; say or wake.";
    }
    if (own && every !== "") {
      return "A follow-up of your own comes once: no every.";
    }
    if (own && (w.h < QUIET[0] || w.h >= QUIET[1])) {
      return "A follow-up of your own comes by day, from " + QUIET[0] + ":00 to " + QUIET[1] + ":00 the user's time: pick an hour then.";
    }
    const db = cloud.db;
    const id = db.transaction(() => {
      db.query("delete from reminders where user = ? and state <> 'on' and coalesce(fired, created) < ?").run(Number(user), now - KEEP);
      const { n } = db.query("select count(*) n from reminders where user = ? and state = 'on'").get(Number(user)) as { n: number };
      if (n >= MOST) {
        return "The user has " + MOST + " reminders pending, the most: cancel one first.";
      }
      // its own, pending or fired, in the week up to this one and in the week from it
      const near = "select count(*) n from reminders where user = ? and own = 1 and state <> 'off' and due > ? and due <= ?";
      const before = (db.query(near).get(Number(user), due - WEEK, due) as { n: number }).n;
      const after = (db.query(near).get(Number(user), due - 1, due + WEEK - 1) as { n: number }).n;
      if (own && Math.max(before, after) >= OWN) {
        return "You already have " + OWN + " follow-ups of your own within a week of then, the most: keep this for when they next talk to you (a line in your notes).";
      }
      const sql = "insert into reminders (user, due, at, tz, day, every, mode, text, own, created) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id";
      return (db.query(sql).get(Number(user), due, Clock.text(w), tz, w.d, every, mode, text, own ? 1 : 0, now) as { id: number }).id;
    }).immediate();
    if (typeof id === "string") {
      return id;
    }
    return Remind.get(cloud, id)!;
  }

  // one pending; null: none
  export function get(cloud: { db: Database }, id: number): Reminder | null {
    const row = cloud.db.query("select * from reminders where id = ? and state = 'on'").get(id) as any;
    return row === null ? null : remind_row(row);
  }

  // the user's pending, the soonest first
  export function list(cloud: { db: Database }, user: string): Reminder[] {
    if (!/^\d+$/.test(String(user))) {
      return [];
    }
    return (cloud.db.query("select * from reminders where user = ? and state = 'on' order by due").all(Number(user)) as any[]).map(remind_row);
  }

  // false: the user has none pending by that id
  export function cancel(cloud: { db: Database }, user: string, id: number): boolean {
    if (!/^\d+$/.test(String(user)) || !Number.isInteger(id)) {
      return false;
    }
    return cloud.db.query("update reminders set state = 'off' where id = ? and user = ? and state = 'on'").run(id, Number(user)).changes === 1;
  }

  // those due of `mine`, the oldest first (a blocked user's: none)
  export function due(cloud: { db: Database }, now: number, mine: (user: string) => boolean = () => true): Reminder[] {
    return (cloud.db.query(DUE).all(now, BATCH) as any[]).map(remind_row).filter((r) => mine(r.user));
  }

  // a reminder due taken to be fired now: one that repeats moves to its
  // next time past now, another ends; false: it was taken, moved or
  // cancelled since it was read
  export function claim(cloud: { db: Database }, r: Reminder, now = Date.now()): boolean {
    const db = cloud.db;
    if (r.every === "") {
      return db.query("update reminders set state = 'done', fired = ? where id = ? and state = 'on' and due = ?").run(now, r.id, r.due).changes === 1;
    }
    let w = Clock.parse(r.at)!;
    let due = r.due;
    while (due <= now) {
      w = Remind.next(w, r.every, r.day);
      due = Clock.utc(w, r.tz);
    }
    return db.query("update reminders set due = ?, at = ?, fired = ? where id = ? and state = 'on' and due = ?").run(due, Clock.text(w), now, r.id, r.due).changes === 1;
  }

  // one of Elumem's own due while the user answers none: ended unsaid
  // (false: taken, moved or cancelled since it was read)
  export function drop(cloud: { db: Database }, r: Reminder): boolean {
    return cloud.db.query("update reminders set state = 'off' where id = ? and state = 'on' and due = ?").run(r.id, r.due).changes === 1;
  }

  // how many of Elumem's own fired for the user since `since` (ms)
  export function unanswered(cloud: { db: Database }, user: string, since: number): number {
    if (!/^\d+$/.test(String(user))) {
      return 0;
    }
    const sql = "select count(*) n from reminders where user = ? and own = 1 and state = 'done' and fired > ?";
    return (cloud.db.query(sql).get(Number(user), since) as { n: number }).n;
  }

  // Firings
  // -------

  // whether the user's app keeps its reminders and says what it showed
  // (it asked for the list: Remind.http)
  export function app(cloud: { db: Database }, user: string): boolean {
    return /^\d+$/.test(String(user)) && cloud.db.query("select 1 from apps where user = ?").get(Number(user)) !== null;
  }

  // a reminder claimed is said: its firing, made now, or the one a phone
  // already made by showing it first (seen: push nothing). One of a user
  // whose app says what it showed is due again in RETRY[0]
  export function fired(cloud: { db: Database }, r: Reminder, now = Date.now()): Firing {
    const db = cloud.db;
    const next = Remind.app(cloud, r.user) ? now + RETRY[0] : null;
    db.query("delete from firings where user = ? and at < ?").run(Number(r.user), now - KEEP);
    db.query("insert or ignore into firings (user, reminder, due, text, at, tries, next) values (?, ?, ?, ?, ?, 1, ?)").run(Number(r.user), r.id, r.due, r.text, now, next);
    return remind_firing(db.query("select * from firings where reminder = ? and due = ?").get(r.id, r.due));
  }

  // those of `mine` no phone showed, due a push again (a blocked user's: none)
  export function unseen(cloud: { db: Database }, now: number, mine: (user: string) => boolean = () => true): Firing[] {
    return (cloud.db.query(UNSHOWN).all(now, BATCH) as any[]).map(remind_firing).filter((f) => mine(f.user));
  }

  // one of those taken to be pushed again now: due once more after the
  // next RETRY, or no more; false: shown, or taken, since it was read
  export function again(cloud: { db: Database }, f: Firing, now = Date.now()): boolean {
    const wait = RETRY[f.tries];
    const next = wait === undefined ? null : now + wait;
    return cloud.db.query("update firings set tries = tries + 1, next = ? where id = ? and tries = ? and seen is null").run(next, f.id, f.tries).changes === 1;
  }

  // a phone showed one: by its firing's id, or by its reminder and the
  // time it was due (the phone's own alarm, which may ring before the
  // server says it: its firing is made here, shown already). false: none
  // of the user's
  export function seen(cloud: { db: Database }, user: string, which: { id?: unknown; reminder?: unknown; due?: unknown }, now = Date.now()): boolean {
    const db = cloud.db;
    const [id, reminder, due] = [Number(which.id), Number(which.reminder), Number(which.due)];
    if (!/^\d+$/.test(String(user))) {
      return false;
    }
    if (Number.isInteger(id)) {
      const row = db.query("update firings set seen = coalesce(seen, ?), next = null where id = ? and user = ? returning id").get(now, id, Number(user));
      return row !== null;
    }
    if (!Number.isInteger(reminder) || !Number.isInteger(due)) {
      return false;
    }
    return db.transaction(() => {
      const old = db.query("update firings set seen = coalesce(seen, ?), next = null where reminder = ? and due = ? and user = ? returning id").get(now, reminder, due, Number(user));
      if (old !== null) {
        return true;
      }
      // not said yet: the user's, pending, said as it is, due then, and by now (a minute's grace for the phone's clock)
      const r = db.query("select * from reminders where id = ? and user = ? and state = 'on' and due = ? and mode = 'say' and own = 0").get(reminder, Number(user), due) as any;
      if (r === null || due > now + 60e3) {
        return false;
      }
      db.query("insert into firings (user, reminder, due, text, at, tries, seen) values (?, ?, ?, ?, ?, 0, ?)").run(Number(user), reminder, due, r.text, now, now);
      return true;
    }).immediate();
  }

  // a firing put off: said again in `minutes`, once, and counted as shown;
  // a string: why not
  export function snooze(cloud: { db: Database }, user: string, id: number, minutes: number, now = Date.now()): Reminder | string {
    const f = Remind.firing(cloud, user, id);
    if (f === null || !Number.isInteger(minutes) || minutes < 1 || minutes > SNOOZE) {
      return f === null ? "No such reminder." : "A snooze is 1 to " + SNOOZE + " minutes.";
    }
    const when = Clock.text(Clock.wall(now + minutes * 60e3, Remind.zone(cloud, user)));
    const made = Remind.add(cloud, user, { when, text: f.text }, now);
    if (typeof made !== "string") {
      Remind.seen(cloud, user, { id }, now);
    }
    return made;
  }

  // one of the user's, by its id; null: none
  export function firing(cloud: { db: Database }, user: string, id: number): Firing | null {
    if (!/^\d+$/.test(String(user)) || !Number.isInteger(id)) {
      return null;
    }
    const row = cloud.db.query("select * from firings where id = ? and user = ?").get(id, Number(user));
    return row === null ? null : remind_firing(row);
  }

  // the same by its reminder and the time it was due: what a phone knows
  // of one its own alarm showed
  export function said(cloud: { db: Database }, user: string, reminder: number, due: number): Firing | null {
    if (!/^\d+$/.test(String(user)) || !Number.isInteger(reminder) || !Number.isInteger(due)) {
      return null;
    }
    const row = cloud.db.query("select * from firings where reminder = ? and due = ? and user = ?").get(reminder, due, Number(user));
    return row === null ? null : remind_firing(row);
  }

  // what a push of a firing carries beside its text: what the app tags its
  // notification with (its reminder and time: the phone's own alarm bears
  // the same, so either replaces the other) and what it answers with
  export function tag(f: Firing): Record<string, string> {
    return { rid: String(f.reminder), due: String(f.due), fid: String(f.id) };
  }

  // the times a reminder is due from its next on: AHEAD of one that repeats
  export function ahead(r: Reminder): number[] {
    const times = [r.due];
    let w = Clock.parse(r.at)!;
    while (r.every !== "" && times.length < AHEAD) {
      w = Remind.next(w, r.every, r.day);
      times.push(Clock.utc(w, r.tz));
    }
    return times;
  }

  // The app
  // -------

  // the app's side of the user's reminders. GET /api/reminders: those
  // pending the user asked for (never Elumem's own), each with its times
  // ahead, and the firings of the last day no phone showed; asking marks
  // the app as one that says what it showed. POST .../seen {id} or
  // {reminder, due}; .../snooze {id, minutes}; .../cancel {id}. null: not
  // this file's, or nobody signed in
  export async function http(cloud: { db: Database }, req: Request, user: User | null): Promise<Response | null> {
    const path = new URL(req.url).pathname;
    if (user === null || (path !== "/api/reminders" && !path.startsWith("/api/reminders/"))) {
      return null;
    }
    const now = Date.now();
    if (path === "/api/reminders" && req.method === "GET") {
      if (/^\d+$/.test(String(user.id))) {
        cloud.db.query("insert into apps (user, at) values (?, ?) on conflict (user) do update set at = excluded.at").run(Number(user.id), now);
      }
      const reminders = Remind.list(cloud, user.id).filter((r) => !r.own).map((r) => ({ id: r.id, due: r.due, at: r.at, tz: r.tz, every: r.every, mode: r.mode, text: r.text, ahead: Remind.ahead(r) }));
      const rows = cloud.db.query("select * from firings where user = ? and seen is null and at > ? order by at desc limit ?").all(Number(user.id) || 0, now - UNSEEN, MOST) as any[];
      const unseen = rows.map(remind_firing).map((f) => ({ id: f.id, reminder: f.reminder, due: f.due, text: f.text, at: f.at }));
      return Response.json({ now, reminders, unseen }, { headers: { "cache-control": "no-store" } });
    }
    if (req.method !== "POST" || !/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      return null;
    }
    const body = await req.json().catch(() => ({})) as any;
    switch (path) {
      case "/api/reminders/seen": {
        const ok = Remind.seen(cloud, user.id, { id: body?.id, reminder: body?.reminder, due: body?.due }, now);
        return ok ? Response.json({ ok: true }) : Response.json({ error: "Lembrete não encontrado." }, { status: 404 });
      }
      case "/api/reminders/snooze": {
        const minutes = Number(body?.minutes);
        const f = body?.id === undefined ? Remind.said(cloud, user.id, Number(body?.reminder), Number(body?.due)) : Remind.firing(cloud, user.id, Number(body.id));
        if (f === null) {
          return Response.json({ error: "Lembrete não encontrado." }, { status: 404 });
        }
        if (!Number.isInteger(minutes) || minutes < 1 || minutes > SNOOZE) {
          return Response.json({ error: "Adie de 1 minuto a 7 dias." }, { status: 400 });
        }
        const made = Remind.snooze(cloud, user.id, f.id, minutes, now);
        if (typeof made === "string") {
          return Response.json({ error: "Não foi possível adiar: há lembretes demais pendentes." }, { status: 400 });
        }
        return Response.json({ ok: true, reminder: { id: made.id, due: made.due, at: made.at, tz: made.tz, every: made.every, mode: made.mode, text: made.text, ahead: Remind.ahead(made) } });
      }
      case "/api/reminders/cancel": {
        const ok = Remind.cancel(cloud, user.id, Number(body?.id));
        return ok ? Response.json({ ok: true }) : Response.json({ error: "Lembrete não encontrado." }, { status: 404 });
      }
      default: {
        return null;
      }
    }
  }

  // the wall time after `w` of one that repeats; `day`: the day of the
  // month first asked
  export function next(w: Wall, every: Every, day: number): Wall {
    const shift = (n: number): Wall => Clock.wall(Clock.flat(w) + n * DAY, "UTC");
    switch (every) {
      case "day": {
        return shift(1);
      }
      case "weekday": {
        const n = [1, 1, 1, 1, 1, 3, 2][Clock.weekday(w)];
        return shift(n);
      }
      case "week": {
        return shift(7);
      }
      case "month": {
        const [y, m] = w.m === 12 ? [w.y + 1, 1] : [w.y, w.m + 1];
        return { ...w, y, m, d: Math.min(day, Clock.days(y, m)) };
      }
      case "year": {
        return { ...w, y: w.y + 1, d: Math.min(day, Clock.days(w.y + 1, w.m)) };
      }
      default: {
        return w;
      }
    }
  }

  // a reminder as the model reads it
  export function show(r: Reminder): string {
    const again = r.every === "" ? "once" : "every " + r.every;
    return "#" + r.id + " · " + Clock.show(Clock.parse(r.at)!) + " · " + again + " · " + (r.own ? "your own" : r.mode) + " · " + r.text.replace(/\s+/g, " ");
  }

  // Clock
  // -----

  // every `tick`, each due of `mine` is handed to `fire`, one at a time
  // (it claims it: Remind.claim), then each firing no phone showed, due
  // a push again, to `push` (Remind.again taken); answers what stops it
  export function start(cloud: { db: Database }, mine: (user: string) => boolean, fire: (r: Reminder) => unknown, tick = TICK, push: (f: Firing) => unknown = () => {}): () => void {
    const failed = new Map<number, number>();
    let busy = false;
    const run = async () => {
      if (busy) {
        return;
      }
      busy = true;
      try {
        const now = Date.now();
        failed.forEach((until, id) => until <= now && failed.delete(id));
        for (const r of Remind.due(cloud, now, mine).filter((r) => !failed.has(r.id))) {
          try {
            await fire(r);
          } catch (err: any) {
            failed.set(r.id, Date.now() + AGAIN);
            console.error("remind: #" + r.id + " failed: " + (err?.stack ?? err));
          }
        }
        for (const f of Remind.unseen(cloud, Date.now(), mine)) {
          if (Remind.again(cloud, f)) {
            await push(f);
          }
        }
      } catch (err: any) {
        console.error("remind: " + (err?.stack ?? err));
      } finally {
        busy = false;
      }
    };
    const timer = setInterval(run, tick);
    return () => clearInterval(timer);
  }

}

// Helpers
// =======

function remind_firing(row: any): Firing {
  return { id: row.id, user: String(row.user), reminder: row.reminder, due: row.due, text: row.text, at: row.at, tries: row.tries, seen: row.seen };
}

function remind_row(row: any): Reminder {
  return { id: row.id, user: String(row.user), due: row.due, at: row.at, tz: row.tz, day: row.day, every: row.every, mode: row.mode, text: row.text, own: row.own === 1, created: row.created };
}
