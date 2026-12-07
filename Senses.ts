// Senses
// ======
// What a user's phone tells Elumem by itself, so it knows a little of
// where they are and what is coming without being told in the chat: the
// city they are in (never coordinates: the app turns a coarse location
// into a city's name on the phone) and their calendar's next days (each
// event's title, time and place, nothing else of it).
//
// Each is the user's own choice in the app, off until they turn it on
// (android Senses.kt). The app sends what it has when it is opened and
// from time to time (POST /api/senses); Elumem reads it at the start of
// every turn's message, after the profile (Server.ts Chat.context), and
// in the night's reflection, where a trip or a full week is something to
// think over.
//
// One file in the user's dir, senses.json, written whole then moved in
// place. What it holds goes stale by itself: a place not confirmed for
// days is said as where they were last seen, then not at all, and a
// calendar not read for days is not shown (STALE).

import * as fs from "node:fs";
import * as config from "./Config.ts";
import type { User } from "./Cloud.ts";
import { Clock } from "./Clock.ts";
import { Disk } from "./Disk.ts";

// Types
// =====

// a city: its names as the phone gave them, when the phone first said it
// (ms) and when it last did
export type Place = { city: string; region: string; country: string; since: number; at: number };

// a calendar event; all_day: its start and end are UTC midnights of its
// first day and of the day after its last (as Android's calendar keeps
// them)
export type Event = { title: string; start: number; end: number; all_day: boolean; where: string };

// what a phone told: where it is and since when, where it was before
// (null: nowhere else known), and the calendar as last read (null: not
// shared) with when it was read
export type Senses = {
  place: Place | null;
  before: { city: string; region: string; country: string; until: number } | null;
  events: Event[] | null;
  events_at: number;
};

// Constants
// =========

const DAY = 864e5;

// the most events kept, a text's most characters, how far ahead an event
// may start to be kept and to be shown
const LIMITS = { events: 40, text: 120, keep: 31 * DAY, show: 7 * DAY, shown: 20 };

// a place said as now for this long, then as last seen, then not at all;
// a calendar shown for this long after it was read
const STALE = { here: 2 * DAY, place: 30 * DAY, events: 3 * DAY };

const NONE: Senses = { place: null, before: null, events: null, events_at: 0 };

const HEAD = "From the user's phone (it tells you this by itself; the user didn't type it):";

// Senses
// ======

export namespace Senses {

  // a user's dir
  export function dir(user: string): string {
    return config.DIR + "/users/" + user;
  }

  // none, or unreadable: nothing told
  export function load(dir: string): Senses {
    try {
      const got = JSON.parse(fs.readFileSync(dir + "/senses.json", "utf8"));
      const ok = got !== null && typeof got === "object" && !Array.isArray(got);
      return ok ? { ...NONE, ...got, events: Array.isArray(got.events) ? got.events : null } : { ...NONE };
    } catch {
      return { ...NONE };
    }
  }

  function save(dir: string, senses: Senses): void {
    const file = dir + "/senses.json";
    fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(file + ".new", JSON.stringify(senses));
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
  }

  // what the app sent, taken in: {place?, events?}, each left as it is
  // when absent and forgotten when null (the user turned it off). null, or
  // why it was refused
  export function take(dir: string, body: any, now = Date.now()): string | null {
    if (body === null || typeof body !== "object" || Array.isArray(body) || (body.place === undefined && body.events === undefined)) {
      return "Envie place ou events.";
    }
    const senses = Senses.load(dir);
    if (body.place === null) {
      senses.place = null;
      senses.before = null;
    } else if (body.place !== undefined) {
      const p = body.place;
      const city = senses_text(p?.city);
      if (p === null || typeof p !== "object" || city === "") {
        return "place precisa de city.";
      }
      const next = { city, region: senses_text(p.region), country: senses_text(p.country) };
      const was = senses.place;
      if (was !== null && senses_same(was, next)) {
        senses.place = { ...was, at: now };
      } else {
        senses.before = was === null ? null : { city: was.city, region: was.region, country: was.country, until: was.at };
        senses.place = { ...next, since: now, at: now };
      }
    }
    if (body.events === null) {
      senses.events = null;
      senses.events_at = 0;
    } else if (body.events !== undefined) {
      if (!Array.isArray(body.events)) {
        return "events precisa ser uma lista.";
      }
      const events: Event[] = [];
      for (const e of body.events) {
        const start = Number(e?.start);
        const end = Number(e?.end);
        const title = senses_text(e?.title);
        if (!Number.isFinite(start) || !Number.isFinite(end) || end < start || title === "") {
          continue;
        }
        if (end <= now - DAY || start > now + LIMITS.keep) {
          continue;
        }
        events.push({ title, start, end, all_day: e.all_day === true, where: senses_text(e.where) });
      }
      events.sort((a, b) => a.start - b.start || a.title.localeCompare(b.title));
      senses.events = events.slice(0, LIMITS.events);
      senses.events_at = now;
    }
    save(dir, senses);
    return null;
  }

  // what the phone told at the start of a turn's message, in the user's
  // zone ("": nothing, or all of it stale)
  export function show(senses: Senses, now: number, tz: string): string {
    const lines: string[] = [];
    const place = senses.place;
    if (place !== null && now - place.at <= STALE.place) {
      const day = (ms: number) => Clock.show(Clock.wall(ms, tz)).slice(0, -6);
      const before = senses.before !== null && now - senses.before.until <= STALE.place ? " Before that: " + senses_name(senses.before) + "." : "";
      lines.push(now - place.at <= STALE.here
        ? "- Where they are: " + senses_name(place) + ", since " + day(place.since) + "." + before
        : "- Where they were last seen: " + senses_name(place) + ", on " + day(place.at) + " (the phone hasn't said since).");
    }
    if (senses.events !== null && now - senses.events_at <= STALE.events) {
      const ahead = senses.events.filter((e) => senses_end(e, tz) > now && senses_start(e, tz) < now + LIMITS.show).sort((a, b) => senses_start(a, tz) - senses_start(b, tz)).slice(0, LIMITS.shown);
      lines.push(ahead.length === 0
        ? "- Their calendar: nothing in the next 7 days."
        : "- Their calendar, next 7 days:\n" + ahead.map((e) => "  - " + senses_event(e, tz)).join("\n"));
    }
    return lines.length === 0 ? "" : HEAD + "\n" + lines.join("\n");
  }

  // an event for a model to read, in the user's zone (Hands.ts says its
  // own asks the same way)
  export function line(e: { title: string; start: number; end: number; all_day: boolean; where: string }, tz: string): string {
    return senses_event(e, tz);
  }

  // The app
  // -------

  // POST /api/senses {place?, events?}: what the phone has now. null: not
  // this file's, or nobody signed in
  export async function http(req: Request, user: User | null, dir: string | null = null): Promise<Response | null> {
    if (user === null || new URL(req.url).pathname !== "/api/senses") {
      return null;
    }
    if (req.method !== "POST" || !/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      return null;
    }
    const body = await req.json().catch(() => null) as any;
    const why = Senses.take(dir ?? Senses.dir(user.id), body);
    return why === null ? Response.json({ ok: true }) : Response.json({ error: why }, { status: 400 });
  }

}

// Functions
// =========

// a text of the phone's as kept: one line, its most characters
function senses_text(text: unknown): string {
  return typeof text !== "string" ? "" : Array.from(text.toWellFormed().replace(/\s+/g, " ").trim()).slice(0, LIMITS.text).join("");
}

function senses_same(a: { city: string; region: string; country: string }, b: { city: string; region: string; country: string }): boolean {
  const low = (s: string) => s.toLowerCase();
  return low(a.city) === low(b.city) && low(a.region) === low(b.region) && low(a.country) === low(b.country);
}

// "Lisboa, Portugal"; a region the same as its city said once
function senses_name(p: { city: string; region: string; country: string }): string {
  return [p.city, p.region.toLowerCase() === p.city.toLowerCase() ? "" : p.region, p.country].filter((s) => s !== "").join(", ");
}

// an all-day event's UTC midnights are days of the user's own calendar:
// when those days start and end where the user is
function senses_start(e: { start: number; all_day: boolean }, tz: string): number {
  return e.all_day ? Clock.utc(Clock.wall(e.start, "UTC"), tz) : e.start;
}

function senses_end(e: Event, tz: string): number {
  return e.all_day ? Clock.utc(Clock.wall(e.end, "UTC"), tz) : e.end;
}

// "Monday, 2026-12-07 15:00 to 16:00: Reunião (Escritório)"
function senses_event(e: { title: string; start: number; end: number; all_day: boolean; where: string }, tz: string): string {
  const where = e.where === "" ? "" : " (" + e.where + ")";
  if (e.all_day) {
    const first = Clock.show(Clock.wall(e.start, "UTC")).slice(0, -6);
    const last = Clock.show(Clock.wall(e.end - DAY, "UTC")).slice(0, -6);
    return first + (e.end - e.start > DAY ? " to " + last : "") + ", all day: " + e.title + where;
  }
  const start = Clock.show(Clock.wall(e.start, tz));
  const end = Clock.show(Clock.wall(e.end, tz));
  const same = start.slice(0, -6) === end.slice(0, -6);
  return start + (e.end === e.start ? "" : " to " + (same ? end.slice(-5) : end)) + ": " + e.title + where;
}
