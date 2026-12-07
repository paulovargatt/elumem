// Hands
// =====
// What Elumem asks a user's phone to do for them, in the phone's own
// apps: put an event in their calendar, set an alarm in their clock. The
// agent's tools `event` and `alarm` (Skills.ts) only ask: each ask waits
// in a queue, the user's app takes it when it next hears of it (a push
// tells it to look; it also looks when opened, back in front and at the
// end of a turn: GET /api/hands), does it there and says how it went
// (POST /api/hands/done). Nothing here supposes a phone that stays
// connected: an ask not taken by its `until` is no longer handed out,
// and Elumem is told so.
//
// The tool waits a few seconds for the phone's answer, so with the app
// open Elumem can say "done" and mean it. An answer that came too late
// for the tool is told at the start of a later turn's message instead
// (Server.ts Chat.context), with what still waits; one the tool already
// gave is not repeated.
//
// One file in the user's dir, hands.json, written whole then moved in
// place: the asks of the last days and when the app last looked.

import * as fs from "node:fs";
import * as config from "./Config.ts";
import type { User } from "./Cloud.ts";
import { Clock } from "./Clock.ts";
import { Disk } from "./Disk.ts";
import { Senses } from "./Senses.ts";

// Types
// =====

// a calendar event to add; all_day: start and end are UTC midnights of
// its first day and of the day after its last (as Android's calendar
// keeps them, and as Senses.ts's events)
export type Event = { title: string; start: number; end: number; all_day: boolean; where: string; notes: string };

// an alarm to set in the phone's clock, at an hour of the phone's own;
// days: the weekdays it repeats on (0: Sunday; none: once)
export type Alarm = { hour: number; minute: number; label: string; days: number[] };

// an ask: when it was made, till when the phone may still do it, how it
// went (note: the phone's own words, for the model) and when that was
// said; told: Elumem already has the outcome (its tool returned it)
export type Ask = { id: number; asked: number; until: number; state: "waiting" | "done" | "failed"; note: string; at: number; told: boolean } & (({ kind: "event" } & Event) | ({ kind: "alarm" } & Alarm));

// a user's file: the next id, when their app last looked (0: never) and
// the asks
export type Kept = { next: number; seen: number; asks: Ask[] };

// Constants
// =========

const DAY  = 864e5;
const HOUR = 36e5;

// the most asks waiting at once and kept at all, for how long they are
// kept, and each text's most characters
const LIMITS = { waiting: 10, asks: 50, keep: 7 * DAY, title: 120, where: 120, notes: 1000, label: 60, note: 200 };

// how long an event may wait for the phone, how far from now it may
// start, and for how long an outcome the tool didn't give is told
const WAITS = { event: DAY, far: 5 * 366 * DAY, tell: DAY };

// how long a tool waits for the phone's answer, and how often it looks
// (tests shorten them)
export const WAIT = { ms: 6000, every: 250 };

const DAYS = ["sun", "mon", "tue", "wed", "thu", "fri", "sat"];
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const TIME = /^([01]\d|2[0-3]):([0-5]\d)$/;

const HEAD = "What you asked of the user's phone (their app does it when it is open and can):";

const START    = "`start` is the user's local time as YYYY-MM-DDTHH:MM, or YYYY-MM-DD for an all-day event.";
const END      = "`end` takes the same form as `start`, and can't come before it.";
const TITLE    = "An event needs a `title`.";
const FAR      = "That is too far from now.";
const WHEN     = "`time` is the hour the alarm rings, as HH:MM on the user's own clock.";
const WEEKDAYS = "`days` is a list of weekdays: " + DAYS.join(", ") + ".";
const FULL     = "The phone already has " + LIMITS.waiting + " things waiting to be done: nothing more until it does them.";
const LATE     = "their app didn't take it in time";

// Hands
// =====

export namespace Hands {

  // a user's dir
  export function dir(user: string): string {
    return config.DIR + "/users/" + user;
  }

  // none, or unreadable: nothing asked
  export function load(dir: string): Kept {
    try {
      const got = JSON.parse(fs.readFileSync(dir + "/hands.json", "utf8"));
      if (got !== null && typeof got === "object" && Array.isArray(got.asks)) {
        return { next: Number(got.next) || 1, seen: Number(got.seen) || 0, asks: got.asks };
      }
    } catch {}
    return { next: 1, seen: 0, asks: [] };
  }

  function save(dir: string, kept: Kept, now: number): void {
    const file = dir + "/hands.json";
    kept.asks = kept.asks.filter((a) => now - a.asked <= LIMITS.keep).slice(-LIMITS.asks);
    fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(file + ".new", JSON.stringify(kept));
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
  }

  // Asking
  // ------

  // an event asked of the phone: `start` and `end` as the user's clock
  // shows them in `tz` (a date alone: all day; no end: an hour, or that
  // day). The ask, or why not
  export function event(dir: string, x: { title?: unknown; start?: unknown; end?: unknown; where?: unknown; notes?: unknown }, tz: string, now = Date.now()): Ask | string {
    const title = hands_text(x.title, LIMITS.title);
    if (title === "") {
      return TITLE;
    }
    const from = String(x.start ?? "").trim();
    const to = x.end === undefined || x.end === null ? "" : String(x.end).trim();
    const all_day = DATE.test(from);
    let start: number;
    let end: number;
    if (all_day) {
      const first = Clock.parse(from + "T00:00");
      const last = to === "" ? first : DATE.test(to) ? Clock.parse(to + "T00:00") : null;
      if (first === null) {
        return START;
      }
      if (last === null || Clock.flat(last) < Clock.flat(first)) {
        return END;
      }
      start = Clock.flat(first);
      end = Clock.flat(last) + DAY;
    } else {
      const first = Clock.parse(from);
      const last = to === "" ? null : Clock.parse(to);
      if (first === null) {
        return START;
      }
      start = Clock.utc(first, tz);
      end = last === null ? start + HOUR : Clock.utc(last, tz);
      if ((to !== "" && last === null) || end < start) {
        return END;
      }
    }
    if (Math.abs(start - now) > WAITS.far) {
      return FAR;
    }
    return ask(dir, { kind: "event", title, start, end, all_day, where: hands_text(x.where, LIMITS.where), notes: hands_text(x.notes, LIMITS.notes, true) }, now + WAITS.event, now);
  }

  // an alarm asked of the phone's clock: `time` as HH:MM, `days` the
  // weekdays it repeats on. One that rings once is the phone's to set
  // only until that hour next comes in `tz`: set later, it would ring a
  // day late
  export function alarm(dir: string, x: { time?: unknown; label?: unknown; days?: unknown }, tz: string, now = Date.now()): Ask | string {
    const m = TIME.exec(String(x.time ?? "").trim());
    if (m === null) {
      return WHEN;
    }
    const days: number[] = [];
    if (x.days !== undefined && x.days !== null) {
      if (!Array.isArray(x.days)) {
        return WEEKDAYS;
      }
      for (const d of x.days) {
        const n = DAYS.indexOf(String(d).trim().toLowerCase().slice(0, 3));
        if (n < 0) {
          return WEEKDAYS;
        }
        if (!days.includes(n)) {
          days.push(n);
        }
      }
      days.sort((a, b) => a - b);
    }
    const hour = Number(m[1]);
    const minute = Number(m[2]);
    const today = Clock.wall(now, tz);
    let rings = Clock.utc({ ...today, h: hour, min: minute }, tz);
    if (rings <= now) {
      const next = Clock.wall(Clock.flat({ ...today, h: 12, min: 0 }) + DAY, "UTC");
      rings = Clock.utc({ ...next, h: hour, min: minute }, tz);
    }
    return ask(dir, { kind: "alarm", hour, minute, label: hands_text(x.label, LIMITS.label), days }, days.length === 0 ? rings : now + DAY, now);
  }

  function ask(dir: string, what: ({ kind: "event" } & Event) | ({ kind: "alarm" } & Alarm), until: number, now: number): Ask | string {
    const kept = Hands.load(dir);
    if (kept.asks.filter((a) => hands_state(a, now) === "waiting").length >= LIMITS.waiting) {
      return FULL;
    }
    const made = { id: kept.next, asked: now, until, state: "waiting", note: "", at: 0, told: false, ...what } as Ask;
    kept.next += 1;
    kept.asks.push(made);
    save(dir, kept, now);
    return made;
  }

  // The phone
  // ---------

  // what waits for the phone, the oldest first; the app looking is also
  // what tells that it knows how to
  export function take(dir: string, now = Date.now()): Ask[] {
    const kept = Hands.load(dir);
    const waiting = kept.asks.filter((a) => hands_state(a, now) === "waiting");
    if (kept.seen === 0 || now - kept.seen > HOUR || waiting.length > 0) {
      kept.seen = now;
      save(dir, kept, now);
    }
    return waiting;
  }

  // the phone says how an ask went. False: no such ask. One already
  // answered stays as it was
  export function done(dir: string, id: unknown, ok: unknown, note: unknown, now = Date.now()): boolean {
    const kept = Hands.load(dir);
    const a = kept.asks.find((a) => a.id === Number(id));
    if (a === undefined) {
      return false;
    }
    if (a.state === "waiting") {
      a.state = ok === true ? "done" : "failed";
      a.note = hands_text(note, LIMITS.note);
      a.at = now;
      save(dir, kept, now);
    }
    return true;
  }

  // Elumem
  // ------

  // an ask's outcome, waited for while the phone may still answer soon
  // (it has looked before: an app that never did won't now), and what the
  // tool says of it. An outcome given here is not told again
  export async function wait(dir: string, id: number, tz: string, ms = WAIT.ms, every = WAIT.every): Promise<{ text: string; fail: boolean }> {
    const until = Date.now() + (Hands.load(dir).seen === 0 ? 0 : ms);
    for (;;) {
      const kept = Hands.load(dir);
      const a = kept.asks.find((a) => a.id === id);
      if (a === undefined) {
        return { text: "The ask was lost.", fail: true };
      }
      if (a.state !== "waiting") {
        a.told = true;
        save(dir, kept, Date.now());
        const note = a.note === "" ? "" : " (" + a.note + ")";
        return a.state === "done"
          ? { text: "Done on their phone: " + Hands.say(a, tz) + note + ".", fail: false }
          : { text: "Not done: " + (a.note === "" ? "the phone couldn't" : a.note) + ". Asked: " + Hands.say(a, tz) + ".", fail: true };
      }
      if (Date.now() >= until) {
        const never = kept.seen === 0 ? " Their app has never looked for things to do: it may be an older version, or they use the web. Tell them it needs the phone's app, up to date." : "";
        const front = a.kind === "alarm" ? "open, in front" : "open";
        return { text: "Asked of their phone (#" + a.id + "): " + Hands.say(a, tz) + ". Not done yet: their app does it when it is " + front + ", and how it went is told to you at the start of a later message. Until then, say you asked, not that it is done." + never, fail: false };
      }
      await Bun.sleep(every);
    }
  }

  // what a turn's message tells of the asks, in the user's zone: those
  // still waiting, and the outcomes Elumem doesn't have yet ("": none)
  export function show(kept: Kept, now: number, tz: string): string {
    const lines: string[] = [];
    for (const a of kept.asks) {
      const state = hands_state(a, now);
      const head = "- #" + a.id + " " + Hands.say(a, tz) + ": ";
      if (state === "waiting") {
        lines.push(head + "still waiting for their app.");
      } else if (state === "late") {
        if (now - a.until <= WAITS.tell) {
          lines.push(head + "not done, " + LATE + ".");
        }
      } else if (!a.told && now - a.at <= WAITS.tell) {
        lines.push(head + (state === "done" ? "done" + (a.note === "" ? "" : " (" + a.note + ")") : "not done" + (a.note === "" ? "" : ", " + a.note)) + ".");
      }
    }
    return lines.length === 0 ? "" : HEAD + "\n" + lines.join("\n");
  }

  // an ask for a model to read: `event Thursday, 2026-12-10 15:00 to
  // 16:00: Dentista (Clínica)`, `alarm 06:30 "Acordar", every mon, wed`
  export function say(a: Ask, tz: string): string {
    if (a.kind === "event") {
      return "event " + Senses.line(a, tz);
    }
    const two = (n: number) => String(n).padStart(2, "0");
    const label = a.label === "" ? "" : " \"" + a.label + "\"";
    return "alarm " + two(a.hour) + ":" + two(a.minute) + label + (a.days.length === 0 ? "" : ", every " + a.days.map((d) => DAYS[d]).join(", "));
  }

  // The app
  // -------

  // GET /api/hands: what waits to be done, each with its id.
  // POST /api/hands/done {id, ok, note}: how one went. null: not this
  // file's, or nobody signed in
  export async function http(req: Request, user: User | null, dir: string | null = null): Promise<Response | null> {
    const path = new URL(req.url).pathname;
    if (user === null || (path !== "/api/hands" && path !== "/api/hands/done")) {
      return null;
    }
    const mine = dir ?? Hands.dir(user.id);
    if (path === "/api/hands") {
      if (req.method !== "GET") {
        return null;
      }
      const hands = Hands.take(mine).map(({ asked, until, state, note, at, told, ...what }) => what);
      return Response.json({ hands }, { headers: { "cache-control": "no-store" } });
    }
    if (req.method !== "POST" || !/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      return null;
    }
    const body = await req.json().catch(() => null) as any;
    if (body === null || typeof body !== "object" || !Hands.done(mine, body.id, body.ok, body.note)) {
      return Response.json({ error: "Pedido desconhecido." }, { status: 400 });
    }
    return Response.json({ ok: true });
  }

}

// Functions
// =========

// a text as kept: one line (lines: its own lines kept), its most characters
function hands_text(text: unknown, most: number, lines = false): string {
  if (typeof text !== "string") {
    return "";
  }
  const flat = lines ? text.toWellFormed().replace(/\r\n?/g, "\n").replace(/[^\S\n]+/g, " ").replace(/\n{3,}/g, "\n\n").trim() : text.toWellFormed().replace(/\s+/g, " ").trim();
  return Array.from(flat).slice(0, most).join("");
}

// an ask's state now: one still waiting past its `until` is late
function hands_state(a: Ask, now: number): "waiting" | "done" | "failed" | "late" {
  return a.state === "waiting" && now >= a.until ? "late" : a.state;
}
