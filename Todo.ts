// Todo
// ====
// A user's pending list: what they said they need to do, or what someone
// asked of them, that has no time set. Elumem keeps it (the tools `todo`
// and `done`, Skills.ts; the night's reflection too): the user never
// types an item or sets anything up. They see the list in their app and
// tick what is done (GET /api/todos, POST /api/todos/done), or say so in
// the chat and Elumem takes it off.
//
// What has a time is not for this list: that is a reminder, an event or
// an offer (Remind.ts, Hands.ts, Offer.ts). An item may carry a day it is
// due by, and nothing rings on it: the list is what Elumem reads at the
// start of every turn (Server.ts Chat.context), and what its night reads
// to judge whether the morning deserves a message (Morning.ts).
//
// It never grows past LIMITS.open items; one taken off is kept for
// LIMITS.keep, so Elumem knows it was done and doesn't put it back.
//
// One file in the user's dir, todos.json, written whole then moved in
// place.

import * as fs from "node:fs";
import * as config from "./Config.ts";
import type { User } from "./Cloud.ts";
import { Clock } from "./Clock.ts";
import { Disk } from "./Disk.ts";

// Types
// =====

// an item: its words, when it was put on the list, the day it is due by
// (the user's own, YYYY-MM-DD; "": none), and when it was taken off (0:
// still pending) and by whom (user: ticked in the app)
export type Todo = { id: number; text: string; made: number; due: string; done: number; by: "" | "user" | "elumem" };

// a user's file: the next id and the items, oldest first
export type Kept = { next: number; items: Todo[] };

// Constants
// =========

const DAY = 864e5;

// the most pending at once, a text's most characters, for how long one
// taken off is kept, and how many of those a turn is told of
const LIMITS = { open: 30, text: 140, keep: 7 * DAY, told: 5 };

const DATE = /^\d{4}-\d{2}-\d{2}$/;

const HEAD = "The user's pending list: what they need to do, with no time set (you keep it with todo and done; they see it in their app and tick what is done):";
const GONE = "Taken off the list lately (never put these back): ";

const TEXT  = "An item needs its `text`: the thing to do, in a few words, as the user will read it.";
const DUE   = "`due` is the day it is due by, as the user's own date YYYY-MM-DD; a thing with an hour is a reminder, not an item.";
const FULL  = "The list already holds " + LIMITS.open + " items, the most: take off what no longer holds (done) before adding.";
const SAME  = "Already on the list: #";
const DONE  = "This was taken off the list not long ago: don't put it back unless they say it came up again.";

// what the app is told, in the user's language
const UNKNOWN = "Essa pendência não está mais na lista.";

// Todo
// ====

export namespace Todo {

  // a user's dir
  export function dir(user: string): string {
    return config.DIR + "/users/" + user;
  }

  // none, or unreadable: an empty list
  export function load(dir: string): Kept {
    try {
      const got = JSON.parse(fs.readFileSync(dir + "/todos.json", "utf8"));
      if (got !== null && typeof got === "object" && Array.isArray(got.items)) {
        const items = got.items.filter((t: any) => t !== null && typeof t === "object" && Number.isFinite(t.id) && typeof t.text === "string");
        const top = items.reduce((max: number, t: Todo) => Math.max(max, t.id), 0);
        return { next: Math.max(Number(got.next) || 1, top + 1), items };
      }
    } catch {}
    return { next: 1, items: [] };
  }

  // written, without what was taken off long ago
  function save(dir: string, kept: Kept, now: number): void {
    const file = dir + "/todos.json";
    kept.items = kept.items.filter((t) => t.done === 0 || now - t.done <= LIMITS.keep);
    fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(file + ".new", JSON.stringify(kept));
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
  }

  // those pending, oldest first
  export function open(kept: Kept): Todo[] {
    return kept.items.filter((t) => t.done === 0);
  }

  // Keeping
  // -------

  // an item put on the list; a string: why not, for the model. The same
  // words as one pending, or as one taken off lately (unless `again`: the
  // user said it came up anew), add nothing
  export function add(dir: string, x: { text?: unknown; due?: unknown; again?: unknown }, now = Date.now()): Todo | string {
    const text = todo_text(x.text, LIMITS.text);
    if (text === "") {
      return TEXT;
    }
    const due = x.due === undefined || x.due === null ? "" : String(x.due).trim();
    if (due !== "" && (!DATE.test(due) || Clock.parse(due + "T00:00") === null)) {
      return DUE;
    }
    const kept = Todo.load(dir);
    const words = todo_words(text);
    const same = kept.items.filter((t) => todo_words(t.text) === words && (t.done === 0 || now - t.done <= LIMITS.keep));
    const pending = same.find((t) => t.done === 0);
    if (pending !== undefined) {
      return SAME + pending.id + ".";
    }
    if (same.length > 0 && x.again !== true) {
      return DONE;
    }
    if (Todo.open(kept).length >= LIMITS.open) {
      return FULL;
    }
    const todo: Todo = { id: kept.next++, text, made: now, due, done: 0, by: "" };
    kept.items.push(todo);
    save(dir, kept, now);
    return todo;
  }

  // a pending item taken off, by the user's tick or by Elumem; null: no
  // such item pending
  export function done(dir: string, id: unknown, by: "user" | "elumem", now = Date.now()): Todo | null {
    const kept = Todo.load(dir);
    const todo = kept.items.find((t) => t.id === Number(id) && t.done === 0);
    if (todo === undefined) {
      return null;
    }
    todo.done = now;
    todo.by = by;
    save(dir, kept, now);
    return todo;
  }

  // Elumem
  // ------

  // an item for a model to read: `#3 "Ligar pro contador", due by
  // 2026-12-11 (since 2026-12-01)`
  export function say(t: Todo, tz: string): string {
    const due = t.due === "" ? "" : ", due by " + t.due;
    return "#" + t.id + " " + JSON.stringify(t.text) + due + " (since " + Clock.text(Clock.wall(t.made, tz)).slice(0, 10) + ")";
  }

  // what a turn's message tells of the list, in the user's zone: what is
  // pending, the oldest first, and what was taken off lately ("": the
  // list is empty and nothing was)
  export function show(kept: Kept, now: number, tz: string): string {
    const open = Todo.open(kept);
    const off = kept.items.filter((t) => t.done !== 0 && now - t.done <= LIMITS.keep).sort((a, b) => b.done - a.done).slice(0, LIMITS.told);
    if (open.length === 0 && off.length === 0) {
      return "";
    }
    const list = open.length === 0 ? HEAD + "\n(nothing pending)" : HEAD + "\n" + open.map((t) => "- " + Todo.say(t, tz)).join("\n");
    const gone = off.length === 0 ? "" : "\n" + GONE + off.map((t) => JSON.stringify(t.text) + " (" + (t.by === "user" ? "they ticked it" : "you") + ", " + Clock.text(Clock.wall(t.done, tz)).slice(5, 10) + ")").join("; ") + ".";
    return list + gone;
  }

  // The app
  // -------

  // GET /api/todos: what is pending, the oldest first. POST
  // /api/todos/done {id}: the user ticked one. null: not this file's, or
  // nobody signed in
  export async function http(req: Request, user: User | null, dir: string | null = null): Promise<Response | null> {
    const path = new URL(req.url).pathname;
    if (user === null || (path !== "/api/todos" && path !== "/api/todos/done")) {
      return null;
    }
    const mine = dir ?? Todo.dir(user.id);
    if (path === "/api/todos") {
      if (req.method !== "GET") {
        return null;
      }
      const todos = Todo.open(Todo.load(mine)).map((t) => ({ id: t.id, text: t.text, due: t.due, made: t.made }));
      return Response.json({ todos }, { headers: { "cache-control": "no-store" } });
    }
    if (req.method !== "POST" || !/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      return null;
    }
    const body = await req.json().catch(() => null) as any;
    if (body === null || typeof body !== "object" || Todo.done(mine, body.id, "user") === null) {
      return Response.json({ error: UNKNOWN }, { status: 409 });
    }
    return Response.json({ ok: true });
  }

}

// Functions
// =========

// a text as kept: one line, its most characters (cut short, it says so)
function todo_text(text: unknown, most: number): string {
  if (typeof text !== "string") {
    return "";
  }
  const all = Array.from(text.toWellFormed().replace(/\s+/g, " ").trim());
  return all.length <= most ? all.join("") : all.slice(0, most - 1).join("") + "…";
}

// a text's words alone, whatever their case, accents and punctuation: two
// items of the same words are one
function todo_words(text: string): string {
  return text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();
}
