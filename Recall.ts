// Recall
// ======
// Finding a message by its words or by its day. The view (Memory.ts)
// shows the whole chat, but the older a message, the less of it: a name
// said once a year ago is inside a line that stands for hundreds of
// messages, reached only if that line's words hint at it. Here Elumem
// asks the chat itself: which messages hold these words (Recall.find),
// what was said on that date (Recall.day). Either answers ids, which
// zoom opens whole. A search leaves out the turn at hand (the user's
// last message and what follows it): it is whole in the view, and holds
// the very words asked for, so it would come first every time.
//
// The index is a file in the user's dir (recall.db: SQLite's FTS5, no
// accents, no case), beside the chat and made from it: every message's
// id, time and kind (`msgs`), and the words of those people wrote
// (KINDS: not tool calls or their output, which would bury them). It is
// brought up to the chat's end as a search starts, so nothing in the
// chat's own code keeps it, and one lost, outdated (VERSION) or broken is
// made anew: the chat is the truth, this is only a way in. It is opened
// for one search and closed, one search of a chat at a time (QUEUE).
// A long chat's first search reads it all, in batches, the server
// answering others between them.

import { Database } from "bun:sqlite";
import * as fs from "node:fs";
import type { Out } from "./Agent.ts";
import { Clock } from "./Clock.ts";
import { Memory } from "./Memory.ts";

// Types
// =====

// what the tool asks: words, and the user's days it is narrowed to
export type Asked = { query: string; from?: string; to?: string; limit?: number };

// Constants
// =========

// the index's shape: another makes it anew
const VERSION = 1;

// the kinds whose words are indexed (an imported chat's AI is "ai")
const KINDS = ["user", "unii", "ai", "work", "note"];

// the messages indexed between two yields; the matches answered (by
// default, at most); a query's most words; the letters from which a
// word also finds its longer forms; an excerpt's words; a day's most
// lines, each one's most characters
const BATCH = 2000;
const SOME  = 8;
const MOST  = 20;
const WORDS = 12;
const LONG  = 4;
const CUT   = 24;
const LINES = 40;
const HEAD  = 140;

const DAY = 864e5;

const SCHEMA = `
create table msgs (id integer primary key, at integer not null, kind text not null);
create index msgs_at on msgs (at);
create virtual table words using fts5(text, tokenize = "unicode61 remove_diacritics 2");
`;

const MATCH = "from words join msgs m on m.id = words.rowid where words match ? and m.at >= ? and m.at < ? and m.id < ?";
const FIND  = "select m.id, m.at, m.kind, snippet(words, 0, '[', ']', '…', " + CUT + ") cut " + MATCH + " order by bm25(words), m.at desc limit ?";
const COUNT = "select count(*) n " + MATCH;

// a chat's searches, one at a time, by its dir
const QUEUE = new Map<string, Promise<unknown>>();

// Recall
// ======

export namespace Recall {

  // the chat's index, open and up to its end (close it); one broken is
  // made anew, once
  export async function sync(mem: Memory): Promise<Database> {
    try {
      return await recall_fill(mem);
    } catch (err: any) {
      console.error("recall: " + mem.dir + ": made anew: " + (err?.message ?? err));
      for (const end of ["", "-journal", "-wal", "-shm"]) {
        fs.rmSync(mem.dir + "/recall.db" + end, { force: true });
      }
      return recall_fill(mem);
    }
  }

  // the messages holding the words asked, the best first; `tz`: the
  // user's zone, which their days and the dates shown are in
  export function find(mem: Memory, tz: string, asked: Asked): Promise<Out> {
    const [all, any, said] = recall_match(String(asked.query ?? ""));
    const range = recall_range(asked.from, asked.to, tz);
    const limit = Math.max(1, Math.min(MOST, Math.floor(Number(asked.limit ?? SOME)) || SOME));
    if (all === null) {
      return Promise.resolve({ text: "No words to search for: `query` is a few distinctive words, as a name or a place.", fail: true });
    }
    if (typeof range === "string") {
      return Promise.resolve({ text: range, fail: true });
    }
    return recall_queue(mem.dir, async () => {
      const db = await Recall.sync(mem);
      try {
        // the turn at hand: from the user's last message on
        const turn = (db.query("select max(id) n from msgs where kind = 'user'").get() as { n: number | null }).n ?? mem.count;
        const rows = (match: string) => db.query(FIND).all(match, range[0], range[1], turn, limit) as Array<{ id: number; at: number; kind: string; cut: string }>;
        const count = (match: string) => (db.query(COUNT).get(match, range[0], range[1], turn) as { n: number }).n;
        const whole = rows(all);
        const some = whole.length > 0 || any === all ? [] : rows(any!);
        const found = whole.length > 0 ? whole : some;
        const within = asked.from !== undefined || asked.to !== undefined ? " in those days" : "";
        if (found.length === 0) {
          return { text: "Nothing in the chat" + within + " holds " + (any === all ? "" : "any of ") + said + ". Try other words for the same thing, or day(date) if you know when.", fail: false };
        }
        const n = count(whole.length > 0 ? all : any!);
        const many = n + (n === 1 ? " message holds " : " messages hold ");
        const head = whole.length > 0 ? many + (any === all ? "" : "all of ") + said + within : "No message" + within + " holds all of " + said + "; " + many + "some";
        const line = (r: (typeof found)[number]) => r.id + " · " + Clock.text(Clock.wall(r.at, tz)).replace("T", " ") + " · " + r.kind + ": " + r.cut.replace(/\s+/g, " ");
        const shown = n > found.length ? ", the best " + found.length + " here" : "";
        return { text: head + shown + " (zoom(id, 1) gives one whole):\n" + found.map(line).join("\n"), fail: false };
      } finally {
        db.close();
      }
    });
  }

  // what was said on a day of the user's (YYYY-MM-DD): its messages' ids,
  // and how each of the user's starts
  export function day(mem: Memory, tz: string, date: string): Promise<Out> {
    const range = recall_range(date, date, tz);
    if (typeof range === "string" || !/^\d{4}-\d\d-\d\d$/.test(String(date ?? ""))) {
      return Promise.resolve({ text: "No day " + JSON.stringify(date ?? "") + ": `date` is the user's local date as YYYY-MM-DD.", fail: true });
    }
    return recall_queue(mem.dir, async () => {
      const db = await Recall.sync(mem);
      try {
        const name = Clock.show(Clock.parse(date + "T00:00")!).slice(0, -6);
        const on = (ms: number) => Clock.text(Clock.wall(ms, tz)).slice(0, 10);
        const ids = (db.query("select id from msgs where at >= ? and at < ? order by id").all(range[0], range[1]) as Array<{ id: number }>).map((r) => r.id);
        if (ids.length === 0) {
          const before = db.query("select at from msgs where at < ? order by at desc limit 1").get(range[0]) as { at: number } | null;
          const after = db.query("select at from msgs where at >= ? order by at limit 1").get(range[1]) as { at: number } | null;
          const near = [before === null ? null : on(before.at) + " before", after === null ? null : on(after.at) + " after"].filter((x) => x !== null);
          return { text: "Nothing was said on " + name + "." + (near.length === 0 ? "" : " The nearest days with messages: " + near.join(", ") + "."), fail: false };
        }
        const sql = "select m.id, substr(words.text, 1, " + (HEAD + 1) + ") text from msgs m join words on words.rowid = m.id where m.at >= ? and m.at < ? and m.kind = 'user' order by m.id limit ?";
        const said = db.query(sql).all(range[0], range[1], LINES + 1) as Array<{ id: number; text: string }>;
        const users = (db.query("select count(*) n from msgs where at >= ? and at < ? and kind = 'user'").get(range[0], range[1]) as { n: number }).n;
        const line = (r: { id: number; text: string }) => r.id + "|" + (r.text.length > HEAD ? r.text.slice(0, HEAD) + "…" : r.text).replace(/\s+/g, " ");
        const more = users > LINES ? "\n(and " + (users - LINES) + " more of theirs)" : "";
        const theirs = said.length === 0 ? " None is the user's." : " The user's (" + users + "), each one's start:\n" + said.slice(0, LINES).map(line).join("\n") + more;
        return { text: name + ": " + ids.length + (ids.length === 1 ? " message, id " : " messages, ids ") + recall_runs(ids) + "." + theirs + "\nzoom(id, 1) gives one whole, and the ones after it are the replies.", fail: false };
      } finally {
        db.close();
      }
    });
  }

}

// Helpers
// =======

// the chat's index, open (made, or made anew if of another version) and
// filled to the chat's end: a message unreadable is kept as a blank, so
// the ids stay whole
async function recall_fill(mem: Memory): Promise<Database> {
  const db = new Database(mem.dir + "/recall.db");
  try {
    db.exec("pragma synchronous = off");
    if ((db.query("pragma user_version").get() as { user_version: number }).user_version !== VERSION) {
      db.exec("drop table if exists words; drop table if exists msgs;" + SCHEMA + "pragma user_version = " + VERSION);
    }
    let done = (db.query("select coalesce(max(id), -1) + 1 n from msgs").get() as { n: number }).n;
    if (done > mem.count) {
      db.exec("delete from words; delete from msgs");
      done = 0;
    }
    const msg = db.query("insert into msgs (id, at, kind) values (?, ?, ?)");
    const word = db.query("insert into words (rowid, text) values (?, ?)");
    while (done < mem.count) {
      const end = Math.min(mem.count, done + BATCH);
      db.transaction(() => {
        for (let i = done; i < end; i++) {
          const root = Memory.message(mem, i);
          const kind = root === null ? "" : root.imported && root.kind === "unii" ? "ai" : root.kind;
          msg.run(i, root === null ? 0 : Date.parse(root.date) || 0, kind);
          if (root !== null && KINDS.includes(kind) && root.text.trim() !== "") {
            word.run(i, root.text);
          }
        }
      })();
      done = end;
      if (done < mem.count) {
        await Bun.sleep(0);
      }
    }
    return db;
  } catch (err) {
    db.close();
    throw err;
  }
}

// a chat's searches run one after another
function recall_queue<T>(dir: string, run: () => Promise<T>): Promise<T> {
  const next = (QUEUE.get(dir) ?? Promise.resolve()).then(run, run);
  const rest = next.catch(() => {}).finally(() => QUEUE.get(dir) === rest && QUEUE.delete(dir));
  QUEUE.set(dir, rest);
  return next;
}

// a query as FTS5 takes it, whatever was typed: for a message holding all
// its words, for one holding any (the same, of one word), and the words
// as told back; "quoted words" come together, a word of LONG letters
// also finds its longer forms. All null: no words
function recall_match(query: string): [string | null, string | null, string] {
  const words = (text: string) => text.toLowerCase().match(/[\p{L}\p{N}]+/gu) ?? [];
  const parts: Array<[string, string]> = [];
  const rest = query.replace(/"([^"]*)"/g, (_, phrase) => {
    const inside = words(phrase);
    if (inside.length > 0) {
      parts.push(['"' + inside.join(" ") + '"', '"' + inside.join(" ") + '"']);
    }
    return " ";
  });
  for (const word of new Set(words(rest))) {
    parts.push(['"' + word + '"' + (word.length >= LONG ? "*" : ""), word]);
  }
  const kept = parts.slice(0, WORDS);
  if (kept.length === 0) {
    return [null, null, ""];
  }
  return [kept.map(([match]) => match).join(" "), kept.map(([match]) => match).join(" OR "), kept.map(([, said]) => said).join(", ")];
}

// the instants (from, before) of the user's days `from` to `to`
// (YYYY-MM-DD each; none: all time); a string: why not
function recall_range(from: string | undefined, to: string | undefined, tz: string): [number, number] | string {
  const day = (date: string) => (/^\d{4}-\d\d-\d\d$/.test(date) ? Clock.parse(date + "T00:00") : null);
  const a = from === undefined ? null : day(String(from));
  const b = to === undefined ? null : day(String(to));
  if ((from !== undefined && a === null) || (to !== undefined && b === null)) {
    return "No such day: `from` and `to` are the user's local dates as YYYY-MM-DD.";
  }
  const start = a === null ? -Infinity : Clock.utc(a, tz);
  const end = b === null ? Infinity : Clock.utc(Clock.wall(Clock.flat(b) + DAY, "UTC"), tz);
  if (start >= end) {
    return "`from` is after `to`.";
  }
  return [Math.max(start, -8.64e15), Math.min(end, 8.64e15)];
}

// ids as runs: 3-7, 12, 20-21
function recall_runs(ids: number[]): string {
  const runs: Array<[number, number]> = [];
  for (const id of ids) {
    const last = runs.at(-1);
    if (last !== undefined && last[1] === id - 1) {
      last[1] = id;
    } else {
      runs.push([id, id]);
    }
  }
  return runs.map(([a, b]) => (a === b ? String(a) : a + "-" + b)).join(", ");
}
