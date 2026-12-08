// Heard
// =====
// What a user's phone overhears for Elumem: the messages that reach them
// on WhatsApp, read off the phone's own notifications by the app (android
// Heard.kt), only once the user turned that on there: one switch, and
// from then on every conversation that notifies, groups too (one they
// muted in WhatsApp notifies nothing, so it is never heard). It is one
// side of each conversation: what others wrote, seldom what the user
// answered, and a voice message or a photo only as its label.
//
// It is food for the night's reflection (Night.ts) and for nothing else:
// no turn of the chat is shown it, no tool reads it, the chat's memory
// and its search never hold it. The night reads what waits, keeps what is
// worth keeping in the profile and its notes (night.txt), may offer to
// schedule what was asked of the user (Offer.ts), and then the messages
// it read are dropped (Heard.forget). So what stays of a day's messages
// is a few lines of the night's own, and this file never grows: it holds
// LIMITS.msgs at most, none older than LIMITS.age, whether or not a night
// came. When there is too much, a group's messages give way before those
// written to the user alone.
//
// One file in the user's dir, heard.json, written whole then moved in
// place: the messages, oldest first, each with the number it was taken
// in as (n), so a night drops exactly those it was shown.

import * as fs from "node:fs";
import * as config from "./Config.ts";
import type { User } from "./Cloud.ts";
import { Clock } from "./Clock.ts";
import { Disk } from "./Disk.ts";

// Types
// =====

// a message: the conversation's name (a person's or a group's), who wrote
// it there (me: the user themself, answering from the notification), its
// text and when it reached the phone (ms)
export type Msg = { n: number; chat: string; group: boolean; from: string; me: boolean; text: string; at: number };

// what waits for the night, and the number the next message gets
export type Heard = { msgs: Msg[]; next: number };

// Constants
// =========

const DAY = 864e5;

// the most messages kept, a text's and a name's most characters, how old
// a message may be, the most a post brings, the most characters a night
// is shown (the newest, when there is more)
const LIMITS = { msgs: 300, text: 400, name: 60, age: 3 * DAY, post: 100, shown: 16000 };

// how often what aged out is swept away (start)
const SWEEP = 15 * 60e3;

const HEAD = "Overheard on the user's WhatsApp since your last night (their phone read these off its notifications because they turned that on; they told you none of it). It is what others wrote to them: their own answers are mostly missing, and a voice message or a photo is only its label. You see it tonight only: after this night it is forgotten.";

// Heard
// =====

export namespace Heard {

  // a user's dir
  export function dir(user: string): string {
    return config.DIR + "/users/" + user;
  }

  // none, or unreadable: nothing waits
  export function load(dir: string): Heard {
    try {
      const got = JSON.parse(fs.readFileSync(dir + "/heard.json", "utf8"));
      const msgs = Array.isArray(got?.msgs) ? got.msgs.filter((m: any) => m !== null && typeof m === "object" && Number.isFinite(m.n) && Number.isFinite(m.at)) : [];
      const top = msgs.reduce((max: number, m: Msg) => Math.max(max, m.n), 0);
      return { msgs, next: Math.max(Number.isFinite(got?.next) ? got.next : 1, top + 1) };
    } catch {
      return { msgs: [], next: 1 };
    }
  }

  // written, or gone with nothing left to hold
  function save(dir: string, heard: Heard): void {
    const file = dir + "/heard.json";
    if (heard.msgs.length === 0) {
      fs.rmSync(file, { force: true });
      return;
    }
    fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(file + ".new", JSON.stringify(heard));
    fs.renameSync(file + ".new", file);
    Disk.wrote(file);
  }

  // what the app sent, taken in: {messages: [{chat, group, from, me,
  // text, at}]}, each kept once however often it is sent, the oldest
  // giving way past the cap; {messages: null}: all of it forgotten (the
  // user turned it off). null, or why it was refused
  export function take(dir: string, body: any, now = Date.now()): string | null {
    if (body === null || typeof body !== "object" || Array.isArray(body) || body.messages === undefined) {
      return "Envie messages.";
    }
    if (body.messages === null) {
      save(dir, { msgs: [], next: 1 });
      return null;
    }
    if (!Array.isArray(body.messages)) {
      return "messages precisa ser uma lista.";
    }
    if (body.messages.length > LIMITS.post) {
      return "No máximo " + LIMITS.post + " mensagens por envio.";
    }
    const heard = Heard.load(dir);
    const key = (m: { chat: string; from: string; me: boolean; at: number; text: string }) => [m.chat, m.me ? "" : m.from, m.at, m.text].join("\u0000");
    const have = new Set(heard.msgs.map(key));
    for (const m of body.messages) {
      const chat = heard_text(m?.chat, LIMITS.name);
      const text = heard_text(m?.text, LIMITS.text);
      const at = Number(m?.at);
      // a phone's clock ahead of ours is no reason to drop what it heard
      if (chat === "" || text === "" || !Number.isFinite(at) || at < now - LIMITS.age || at > now + DAY) {
        continue;
      }
      const msg = { chat, group: m.group === true, from: heard_text(m.from, LIMITS.name) || chat, me: m.me === true, text, at: Math.min(at, now) };
      if (have.has(key(msg))) {
        continue;
      }
      have.add(key(msg));
      heard.msgs.push({ n: heard.next++, ...msg });
    }
    heard.msgs = heard_fit(heard.msgs.filter((m) => m.at >= now - LIMITS.age), LIMITS.msgs);
    save(dir, heard);
    return null;
  }

  // the number of the newest message that waits, none older than the cap
  // (0: nothing waits)
  export function top(heard: Heard, now: number): number {
    return heard.msgs.filter((m) => m.at >= now - LIMITS.age).reduce((max, m) => Math.max(max, m.n), 0);
  }

  // what a night reads: the messages up to number `top`, by conversation
  // (the one that spoke first comes first), each conversation's by day,
  // in the user's zone ("": nothing). Past LIMITS.shown, what was written
  // to the user alone comes before a group's, and the newest before the
  // oldest
  export function show(heard: Heard, now: number, tz: string, top: number): string {
    const all = heard.msgs.filter((m) => m.n <= top && m.at >= now - LIMITS.age).sort((a, b) => a.at - b.at || a.n - b.n);
    const pick = new Set<number>();
    let size = 0;
    for (const group of [false, true]) {
      for (let i = all.length - 1; i >= 0; i--) {
        if (all[i].group !== group) {
          continue;
        }
        if (size + all[i].text.length + 24 > LIMITS.shown) {
          break;
        }
        size += all[i].text.length + 24;
        pick.add(all[i].n);
      }
    }
    const msgs = all.filter((m) => pick.has(m.n));
    const from = all.length - msgs.length;
    if (msgs.length === 0) {
      return "";
    }
    const chats = new Map<string, Msg[]>();
    for (const m of msgs) {
      const name = m.chat + (m.group ? " (group)" : "");
      chats.set(name, [...(chats.get(name) ?? []), m]);
    }
    const lines: string[] = [];
    for (const [name, list] of chats) {
      lines.push("## " + name);
      let day = "";
      for (const m of list) {
        const when = Clock.show(Clock.wall(m.at, tz));
        if (when.slice(0, -6) !== day) {
          day = when.slice(0, -6);
          lines.push(day);
        }
        lines.push("- " + when.slice(-5) + " " + (m.me ? "the user" : m.from) + ": " + m.text);
      }
    }
    const left = from === 0 ? "" : "\n(" + from + " more messages are not shown: there were too many. Groups' gave way first, then the oldest.)";
    return HEAD + left + "\n\n" + lines.join("\n");
  }

  // what aged out goes, for every user this process holds (`mine`), every
  // `tick`, whether or not a night comes (a blocked user, nights off, a
  // phone that stopped telling: signed out, lost): nothing is kept past
  // LIMITS.age and a tick, as the app and the privacy page promise. A
  // file that can't be written now is tried again at the next tick. The
  // stop
  export function start(mine: (user: string) => boolean, tick = SWEEP): () => void {
    const run = () => {
      const now = Date.now();
      let users: string[] = [];
      try {
        users = fs.readdirSync(config.DIR + "/users");
      } catch {}
      for (const user of users) {
        if (!mine(user) || !fs.existsSync(Heard.dir(user) + "/heard.json")) {
          continue;
        }
        try {
          Heard.forget(Heard.dir(user), 0, now);
        } catch (err: any) {
          console.error("heard: user " + user + ": " + (err?.message ?? err));
        }
      }
    };
    run();
    const timer = setInterval(run, tick);
    return () => clearInterval(timer);
  }

  // a night read the messages up to number `top`: they are dropped, with
  // what aged out meanwhile (top 0: only what aged out: start's sweep)
  export function forget(dir: string, top: number, now = Date.now()): void {
    const heard = Heard.load(dir);
    const msgs = heard.msgs.filter((m) => m.n > top && m.at >= now - LIMITS.age);
    if (msgs.length !== heard.msgs.length) {
      save(dir, { msgs, next: heard.next });
    }
  }

  // The app
  // -------

  // POST /api/heard {messages}: what the phone overheard since it last
  // told, or null to forget it all. null: not this file's, or nobody
  // signed in
  export async function http(req: Request, user: User | null, dir: string | null = null): Promise<Response | null> {
    if (user === null || new URL(req.url).pathname !== "/api/heard") {
      return null;
    }
    if (req.method !== "POST" || !/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      return null;
    }
    const body = await req.json().catch(() => null) as any;
    const why = Heard.take(dir ?? Heard.dir(user.id), body);
    return why === null ? Response.json({ ok: true }) : Response.json({ error: why }, { status: 400 });
  }

}

// Functions
// =========

// the messages, oldest first, cut to `most`: a group's oldest give way
// first, so a loud group never pushes out what was written to the user
// alone; then the oldest of all
function heard_fit(msgs: Msg[], most: number): Msg[] {
  let over = msgs.length - most;
  if (over <= 0) {
    return msgs;
  }
  return msgs.filter((m) => !(m.group && over-- > 0)).slice(-most);
}

// a text of the phone's as kept: one line, its most characters (cut
// short, it says so)
function heard_text(text: unknown, most: number): string {
  if (typeof text !== "string") {
    return "";
  }
  const all = Array.from(text.toWellFormed().replace(/\s+/g, " ").trim());
  return all.length <= most ? all.join("") : all.slice(0, most - 1).join("") + "…";
}
