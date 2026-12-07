// Morning
// =======
// The message Elumem may leave for a user's morning: what the night's
// reflection (Night.ts) judged worth telling them as their day starts,
// written by it in the small hours (the tool `morning`, Skills.ts) and
// said at SAY o'clock where they are, as a message of Elumem's in the
// chat and a push to their phones, with no call (Server.ts Chat.morning).
//
// Most nights leave none: the night writes one only when the day ahead
// holds something they would be glad to be told (night.txt). And the
// brakes here hold whatever the model judges: one a morning, WEEK a week
// at most, and none while the last IGNORED went unanswered (the user
// wrote nothing after them). One whose user wrote before it was due is
// not sent: they are already here, and the turn they started is told
// what it said (Morning.show), once. One not said within LATE of its
// hour (the server was down) is dropped: a morning's word is no good in
// the afternoon.
//
// The user sets nothing up and turns nothing on.

import type { Database } from "bun:sqlite";
import { Clock } from "./Clock.ts";
import { Remind } from "./Remind.ts";

// Types
// =====

// waiting: to be said at `due`; said; unsent: the user wrote first;
// dropped: its hour passed with nobody to say it
export type State = "waiting" | "said" | "unsent" | "dropped";

// at: when it was said, or ended unsaid (ms); answered: the user wrote
// after it was said; told: a turn was told it ended unsent
export type Morning = { id: number; user: string; text: string; due: number; state: State; at: number | null; answered: boolean; told: number | null; created: number };

// Constants
// =========

const DAY  = 864e5;
const HOUR = 36e5;

// the hour of the user's morning it is said at, and how long past it one
// may still be said
const SAY  = 8;
const LATE = 3 * HOUR;

// the most said in a week, and how many unanswered in a row end them
// until the user writes again
const WEEK    = 4;
const IGNORED = 2;

// a text's most characters and lines, how long ended ones are kept, how
// many of the last a night is shown and how much of each
const LIMITS = { text: 600, lines: 8, keep: 30 * DAY, shown: 3, cut: 240 };

// how often the clock looks for those to say
const TICK = 60_000;

const NO_USER = "This account takes no morning messages.";
const TEXT    = "A morning message needs its `text`, as the user will read it.";
const NONE    = "No morning message of yours was waiting.";
const WEEKLY  = "They already got " + WEEK + " morning messages this week, the most: none tomorrow. Keep what matters in your notes.";
const QUIET   = "They answered none of your last " + IGNORED + " morning messages: no more until they write to you again. Let them be.";

const UNSENT = "You left this for their morning in your night's reflection; they wrote before its hour, so it was not sent. If part of it still matters, say it now, in this reply's own words:";
const LAST   = "Your last morning messages (" + WEEK + " a week at most; they stop while the user answers none):";

const DUE = `select g.* from mornings g left join members m on m.user = g.user
  where g.state = 'waiting' and g.due <= ? and coalesce(m.blocked, 0) = 0 order by g.due limit 100`;

// Morning
// =======

export namespace Morning {

  export const SCHEMA = `
create table if not exists mornings (
  id       integer primary key autoincrement,
  user     integer not null,
  text     text    not null,
  due      integer not null,
  state    text    not null default 'waiting',
  at       integer,
  answered integer not null default 0,
  told     integer,
  created  integer not null
);
create index if not exists mornings_user on mornings (user, state);
create index if not exists mornings_due on mornings (due) where state = 'waiting';
create trigger if not exists mornings_go after delete on users begin
  delete from mornings where user = old.id;
end;
`;

  // Writing
  // -------

  // the night's message for the user's next morning; a string: why not,
  // for the model. Written again the same night, it replaces the one
  // waiting; empty: that one is taken back (null)
  export function add(cloud: { db: Database }, user: string, words: unknown, now = Date.now()): Morning | string | null {
    if (!/^\d+$/.test(String(user))) {
      return NO_USER;
    }
    const text = morning_text(words);
    const db = cloud.db;
    const id = db.transaction(() => {
      morning_tidy(db, user, now);
      const waiting = db.query("select id from mornings where user = ? and state = 'waiting'").get(Number(user)) as { id: number } | null;
      if (text === "") {
        if (waiting === null) {
          return typeof words === "string" && words.trim() === "" ? NONE : TEXT;
        }
        db.query("delete from mornings where id = ?").run(waiting.id);
        return null;
      }
      if (waiting !== null) {
        db.query("update mornings set text = ? where id = ?").run(text, waiting.id);
        return waiting.id;
      }
      const count = (sql: string, ...args: number[]) => (db.query("select count(*) n from mornings where user = ? and " + sql).get(Number(user), ...args) as { n: number }).n;
      if (count("state = 'said' and answered = 0") >= IGNORED) {
        return QUIET;
      }
      if (count("state = 'said' and at > ?", now - 7 * DAY) >= WEEK) {
        return WEEKLY;
      }
      const due = morning_hour(now, Remind.zone(cloud, user));
      return (db.query("insert into mornings (user, text, due, created) values (?, ?, ?, ?) returning id").get(Number(user), text, due, now) as { id: number }).id;
    }).immediate();
    return typeof id === "number" ? Morning.get(cloud, id)! : id;
  }

  export function get(cloud: { db: Database }, id: number): Morning | null {
    const row = cloud.db.query("select * from mornings where id = ?").get(id);
    return row === null ? null : morning_row(row);
  }

  // what the tool says of one just left, or taken back (null)
  export function made(m: Morning | null, tz: string): string {
    if (m === null) {
      return "Taken back: nothing of yours reaches them in the morning.";
    }
    return "Left for " + Clock.now(m.due, tz) + ": they get it then on their phone, as a message of yours in the chat. Calling again tonight replaces it; an empty `text` takes it back.";
  }

  // Saying
  // ------

  // those of `mine` whose hour came; one whose hour passed LATE ago is
  // dropped instead
  export function due(cloud: { db: Database }, now: number, mine: (user: string) => boolean = () => true): Morning[] {
    cloud.db.query("update mornings set state = 'dropped', at = ? where state = 'waiting' and due < ?").run(now, now - LATE);
    return (cloud.db.query(DUE).all(now) as any[]).map(morning_row).filter((m) => mine(m.user));
  }

  // taken to be said, once: false when it no longer waits
  export function claim(cloud: { db: Database }, m: Morning, now = Date.now()): boolean {
    return cloud.db.query("update mornings set state = 'said', at = ? where id = ? and state = 'waiting'").run(now, m.id).changes === 1;
  }

  // the user wrote at `last` (ms): what was said before that is answered,
  // and one still waiting, left before that, is not sent
  export function wrote(cloud: { db: Database }, user: string, last: number, now = Date.now()): void {
    if (!/^\d+$/.test(String(user)) || last <= 0) {
      return;
    }
    cloud.db.query("update mornings set answered = 1 where user = ? and state = 'said' and answered = 0 and at <= ?").run(Number(user), last);
    cloud.db.query("update mornings set state = 'unsent', at = ? where user = ? and state = 'waiting' and created <= ?").run(now, Number(user), last);
  }

  // Elumem
  // ------

  // what a turn's message tells of them: one that ended unsent because
  // the user wrote first, until Morning.heard. night: what the night's
  // reflection reads instead, its last ones and whether each was answered
  // ("": nothing)
  export function show(cloud: { db: Database }, user: string, now: number, tz: string, night = false): string {
    if (!/^\d+$/.test(String(user))) {
      return "";
    }
    const db = cloud.db;
    if (!night) {
      const rows = (db.query("select * from mornings where user = ? and state = 'unsent' and told is null order by id").all(Number(user)) as any[]).map(morning_row);
      return rows.length === 0 ? "" : UNSENT + "\n" + rows.map((m) => m.text).join("\n\n");
    }
    const rows = (db.query("select * from mornings where user = ? and state = 'said' and at > ? order by id desc limit ?").all(Number(user), now - 7 * DAY, LIMITS.shown) as any[]).map(morning_row).reverse();
    if (rows.length === 0) {
      return "";
    }
    const cut = (text: string) => {
      const all = Array.from(text.replace(/\s+/g, " "));
      return all.length <= LIMITS.cut ? all.join("") : all.slice(0, LIMITS.cut - 1).join("") + "…";
    };
    return LAST + "\n" + rows.map((m) => "- " + Clock.now(m.at ?? m.due, tz) + " (" + (m.answered ? "they wrote after it" : "no word from them since") + "): " + cut(m.text)).join("\n");
  }

  // Elumem has read what ended unsent (Morning.show, in a turn's
  // message): it is not told again
  export function heard(cloud: { db: Database }, user: string, now = Date.now()): void {
    if (/^\d+$/.test(String(user))) {
      cloud.db.query("update mornings set told = ? where user = ? and state = 'unsent' and told is null").run(now, Number(user));
    }
  }

  // The clock
  // ---------

  // every `tick`, each one due of `mine` is handed to `say`, which claims
  // it (Morning.claim); answers what stops it
  export function start(cloud: { db: Database }, mine: (user: string) => boolean, say: (m: Morning) => unknown, tick = TICK): () => void {
    let busy = false;
    const run = async () => {
      if (busy) {
        return;
      }
      busy = true;
      try {
        for (const m of Morning.due(cloud, Date.now(), mine)) {
          try {
            await say(m);
          } catch (err: any) {
            console.error("morning: user " + m.user + " failed: " + (err?.stack ?? err));
          }
        }
      } catch (err: any) {
        console.error("morning: " + (err?.stack ?? err));
      } finally {
        busy = false;
      }
    };
    const timer = setInterval(run, tick);
    return () => clearInterval(timer);
  }

}

// Functions
// =========

function morning_row(row: any): Morning {
  return { id: row.id, user: String(row.user), text: row.text, due: row.due, state: row.state, at: row.at, answered: row.answered === 1, told: row.told, created: row.created };
}

// a text as kept: its lines trimmed, no empty ones, LIMITS.lines and
// LIMITS.text at most (cut short, it says so)
function morning_text(text: unknown): string {
  if (typeof text !== "string") {
    return "";
  }
  const lines = text.toWellFormed().split(/\r?\n/).map((line) => line.replace(/\s+/g, " ").trim()).filter((line) => line !== "").slice(0, LIMITS.lines);
  const all = Array.from(lines.join("\n"));
  return all.length <= LIMITS.text ? all.join("") : all.slice(0, LIMITS.text - 1).join("") + "…";
}

// when the user's clock next shows SAY o'clock
function morning_hour(now: number, tz: string): number {
  const today = Clock.wall(now, tz);
  const at = Clock.utc({ ...today, h: SAY, min: 0 }, tz);
  if (at >= now) {
    return at;
  }
  const next = Clock.wall(Clock.flat({ ...today, h: 12, min: 0 }) + DAY, "UTC");
  return Clock.utc({ ...next, h: SAY, min: 0 }, tz);
}

// what waited past its hour ends, and what ended long ago goes
function morning_tidy(db: Database, user: string, now: number): void {
  db.query("update mornings set state = 'dropped', at = ? where user = ? and state = 'waiting' and due < ?").run(now, Number(user), now - LATE);
  db.query("delete from mornings where user = ? and state <> 'waiting' and created < ?").run(Number(user), now - LIMITS.keep);
}
