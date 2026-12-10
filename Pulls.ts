// Pulls
// =====
// Scheduled reads: Hooks.ts the other way round. Instead of a system
// telling Elumem when something happens, Elumem asks it, at the times the
// admin set: every N minutes (15 at least), every day, every week or every
// month at an hour of the user's clock. Any address that answers a GET
// with text serves (JSON as Source.ts's short lines), with any headers the
// admin gives it (a key, a bearer); Elumem knows none by name.
//
// The admin makes each one in the panel (Admin.ts, POST
// /api/admin/users/<id>/pulls): a name, the address, its headers, when,
// what matters from it in their words, and how it is handled (the mode,
// as a hook's). The address leaves the server only masked (Source.mask),
// the model sees only its host, and the headers leave only by their
// names; their values, and what the address hides, are hidden in what an
// answer says back (Source.get). A redirect elsewhere never carries them.
//
// What a read brings becomes an event of the hook it is (a row of `hooks`
// of kind 'pull'), and from there all is a hook's: judged by one small
// call with no tools, told as a message of Elumem's, kept for the night
// or skipped, within the same brakes (Hooks.ts). Each read is compared
// with the one before, line by line, a line whose only change is a time
// or a timestamp counting as the same:
// - a frequent read (every N minutes) is a watch: its first read is only
//   kept, and later ones become an event only when something changed, so
//   a watch costs no call while nothing happens;
// - a daily, weekly or monthly one is a report: always an event, with
//   what changed since the last, so Elumem can say "30% below last week".
// A read that fails makes no event; the panel says why, and how many in a
// row. A report the server missed by over LATE (it was down) is skipped
// to its next time: a morning's figures are no good in the evening.

import type { Database } from "bun:sqlite";
import { Clock } from "./Clock.ts";
import { Hooks, type Mode } from "./Hooks.ts";
import { Remind } from "./Remind.ts";
import { Source } from "./Source.ts";

// Types
// =====

// when: every N minutes, or at an hour ("HH:MM") every day, a weekday's
// (0: Sunday) or a month's day (past a short month's end: its last day)
export type Every =
  | { kind: "every"; minutes: number }
  | { kind: "day"; at: string }
  | { kind: "week"; day: number; at: string }
  | { kind: "month"; day: number; at: string };

// a read as the panel shows it: the address masked, its headers by name
export type Pull = {
  id: number; user: string; name: string; note: string; mode: Mode; url: string; host: string; heads: string[]; every: Every;
  next: number | null; ran: number | null; fails: number; error: string | null; made: number; last: number | null; count: number;
};

// a read's fields, as the admin sends them; headers: name to value
export type Fields = { name?: unknown; note?: unknown; mode?: unknown; url?: unknown; headers?: unknown; every?: unknown };

// what a test saw
export type Test = { ok: boolean; status: number | null; bytes: number; ms: number; error: string | null; text: string };

// Constants
// =========

const MIN  = 60e3;
const HOUR = 36e5;
const DAY  = 864e5;

// the most: reads a user, headers a read, a header value's characters, an
// address's; minutes between reads, least and most; how much of the
// answer an event holds, and of what changed
export const LIMITS = { pulls: 20, heads: 10, head: 2000, url: 2000, least: 15, most: 7 * 24 * 60, now: 10000, diff: 4000 };

// a report missed by more than this is skipped to its next time
const LATE = 3 * HOUR;

// how often the clock looks for reads due, and how many run at once
const TICK = 30_000;
const AT_ONCE = 4;

// headers no read may set
const BARRED = new Set(["host", "content-length", "transfer-encoding", "connection", "upgrade", "te", "trailer", "keep-alive", "proxy-connection", "cookie2"]);
const NAME = /^[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}$/;
const HOUR_AT = /^([01]\d|2[0-3]):[0-5]\d$/;

// a time or a timestamp in a line: a change of only these is no change
const TIMES = /\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?|\b1\d{9}(?:\d{3})?\b/g;

const DAYS_PT = ["domingo", "segunda", "terça", "quarta", "quinta", "sexta", "sábado"];
const DAYS_EN = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"];
const MODES_PT: Record<Mode, string> = { judge: "o Elumem decide", always: "sempre avisa", night: "só à noite" };

// Pulls
// =====

export namespace Pulls {

  // The admin's
  // -----------

  // a user's reads, oldest first, each with its last events
  export function list(cloud: { db: Database }, user: string, recent = 5): Array<Pull & { events: Array<{ at: number; state: string; text: string; said: string | null }> }> {
    const rows = (cloud.db.query("select * from hooks where user = ? and kind = 'pull' order by id").all(Number(user)) as any[]).map(pulls_row);
    return rows.map((pull) => ({
      ...pull,
      events: (cloud.db.query("select at, state, text, said from hook_events where hook = ? order by id desc limit ?").all(pull.id, recent) as any[]).map((e) => ({ at: e.at, state: e.state, text: pulls_cut(e.text, 400), said: e.said })),
    }));
  }

  export function get(cloud: { db: Database }, user: string, id: unknown): Pull | null {
    const row = pulls_raw(cloud, user, id);
    return row === null ? null : pulls_row(row);
  }

  // a new read, its first time set; it, or why not (to the admin, pt-BR)
  export function add(cloud: { db: Database }, user: string, fields: Fields, now = Date.now()): Pull | string {
    const f = pulls_fields(fields, true);
    if (typeof f === "string") {
      return f;
    }
    const db = cloud.db;
    const n = (db.query("select count(*) n from hooks where user = ? and kind = 'pull'").get(Number(user)) as { n: number }).n;
    if (n >= LIMITS.pulls) {
      return "Cada pessoa tem no máximo " + LIMITS.pulls + " buscas agendadas.";
    }
    const next = Pulls.next(f.every!, now, Remind.zone(cloud, user));
    const row = db.query("insert into hooks (user, name, note, mode, made, kind, url, heads, every, next) values (?, ?, ?, ?, ?, 'pull', ?, ?, ?, ?) returning id")
      .get(Number(user), f.name!, f.note ?? "", f.mode ?? "judge", now, f.url!, JSON.stringify(f.headers ?? {}), JSON.stringify(f.every), next) as { id: number };
    return Pulls.get(cloud, user, row.id)!;
  }

  // a read changed: what is sent changes (url "" or absent: kept; headers
  // absent: kept, null: none, an object: these). A new address forgets
  // the last read (there is nothing to compare with); a new time is
  // counted from now
  export function edit(cloud: { db: Database }, user: string, id: unknown, fields: Fields, now = Date.now()): Pull | string {
    const row = pulls_raw(cloud, user, id);
    if (row === null) {
      return "Busca não encontrada.";
    }
    const f = pulls_fields({ ...fields, url: fields.url === "" ? undefined : fields.url }, false);
    if (typeof f === "string") {
      return f;
    }
    const db = cloud.db;
    for (const key of ["name", "note", "mode"] as const) {
      if (f[key] !== undefined) {
        db.query("update hooks set " + key + " = ? where id = ?").run(f[key]!, row.id);
      }
    }
    if (f.url !== undefined && f.url !== row.url) {
      db.query("update hooks set url = ?, prev = null, prev_at = null, fails = 0, error = null where id = ?").run(f.url, row.id);
    }
    if (f.headers !== undefined) {
      db.query("update hooks set heads = ? where id = ?").run(JSON.stringify(f.headers), row.id);
    }
    if (f.every !== undefined) {
      db.query("update hooks set every = ?, next = ? where id = ?").run(JSON.stringify(f.every), Pulls.next(f.every, now, Remind.zone(cloud, user)), row.id);
    }
    return Pulls.get(cloud, user, row.id)!;
  }

  // a read gone, with its events
  export function remove(cloud: { db: Database }, user: string, id: unknown): boolean {
    return cloud.db.query("delete from hooks where id = ? and user = ? and kind = 'pull'").run(Number(id) || 0, Number(user)).changes === 1;
  }

  // what the admin's history says of one
  export function label(pull: Pull): string {
    return "\"" + pull.name + "\" (" + pull.host + ", " + Pulls.when(pull.every) + ", " + MODES_PT[pull.mode] + ")";
  }

  // when it runs, as the panel says it
  export function when(every: Every, en = false): string {
    if (every.kind === "every") {
      const m = every.minutes;
      const span = m % 60 === 0 ? m / 60 + " h" : m + " min";
      return en ? "every " + span : "a cada " + span;
    }
    if (every.kind === "day") {
      return en ? "every day at " + every.at : "todo dia às " + every.at;
    }
    if (every.kind === "week") {
      const day = every.day === 0 || every.day === 6 ? "todo " + DAYS_PT[every.day] : "toda " + DAYS_PT[every.day] + "-feira";
      return en ? "every " + DAYS_EN[every.day] + " at " + every.at : day + " às " + every.at;
    }
    return en ? "on day " + every.day + " of every month at " + every.at : "todo dia " + every.day + " do mês às " + every.at;
  }

  // its next time after `after`, on the user's clock
  export function next(every: Every, after: number, tz: string): number {
    if (every.kind === "every") {
      return after + every.minutes * MIN;
    }
    const [h, min] = every.at.split(":").map(Number);
    const today = Clock.wall(after, tz);
    for (let k = 0; k <= 62; k++) {
      const d = Clock.wall(Clock.flat({ ...today, h: 12, min: 0 }) + k * DAY, "UTC");
      if (every.kind === "week" && Clock.weekday(d) !== every.day) {
        continue;
      }
      if (every.kind === "month" && d.d !== Math.min(every.day, Clock.days(d.y, d.m))) {
        continue;
      }
      const at = Clock.utc({ ...d, h, min }, tz);
      if (at > after) {
        return at;
      }
    }
    return after + DAY;
  }

  // a read now, changing nothing: how it answered and the start of what
  // the model would read (null: no such read)
  export async function test(cloud: { db: Database }, user: string, id: unknown): Promise<Test | null> {
    const row = pulls_raw(cloud, user, id);
    if (row === null) {
      return null;
    }
    const got = await Source.get(row.url, pulls_heads(row));
    return {
      ok    : got.ok,
      status: got.status,
      bytes : got.bytes,
      ms    : got.ms,
      error : got.ok ? null : "O sistema " + Source.why(got)[0] + ".",
      text  : got.ok ? pulls_cut(got.text, 1500) : "",
    };
  }

  // Reading
  // -------

  // a read run: fetched, compared with the last, an event made if it is
  // one (a report always; a watch when something changed); what came of it
  export async function run(cloud: { db: Database }, id: number, now = Date.now()): Promise<"event" | "same" | "first" | "failed" | "gone"> {
    const row = cloud.db.query("select * from hooks where id = ? and kind = 'pull'").get(id) as any;
    if (row === null) {
      return "gone";
    }
    const got = await Source.get(row.url, pulls_heads(row));
    const db = cloud.db;
    if (!got.ok) {
      db.query("update hooks set ran = ?, fails = fails + 1, error = ? where id = ?").run(now, "O sistema " + Source.why(got)[0] + ".", id);
      return "failed";
    }
    db.query("update hooks set ran = ?, fails = 0, error = null, prev = ?, prev_at = ? where id = ?").run(now, got.text, now, id);
    const every = JSON.parse(row.every) as Every;
    const watch = every.kind === "every";
    const prev: string | null = row.prev ?? null;
    const changed = prev === null ? null : pulls_diff(prev, got.text);
    if (watch && (prev === null || changed === "")) {
      return prev === null ? "first" : "same";
    }
    const tz = Remind.zone(cloud, String(row.user));
    const since = prev === null || row.prev_at === null
      ? "This is its first read: there is nothing to compare with yet."
      : changed === ""
        ? "Nothing changed since its last read (" + Clock.now(row.prev_at, tz) + ")."
        : "What changed since its last read (" + Clock.now(row.prev_at, tz) + "), lines gone (-) and come (+):\n" + changed;
    const text = "Read from " + Source.host(row.url) + ", " + Pulls.when(every, true) + ". " + since + "\n\nWhat it holds now:\n" + pulls_cut(got.text, LIMITS.now);
    Hooks.put(cloud, row, "pull:" + now + ":" + crypto.randomUUID(), text, now);
    return "event";
  }

  // the reads of `mine` due now, of users not blocked
  export function due(cloud: { db: Database }, now: number, mine: (user: string) => boolean = () => true): number[] {
    const rows = cloud.db.query(`select h.id, h.user from hooks h left join members m on m.user = h.user
      where h.kind = 'pull' and h.next <= ? and coalesce(m.blocked, 0) = 0 order by h.next limit 200`).all(now) as Array<{ id: number; user: number }>;
    return rows.filter((r) => mine(String(r.user))).map((r) => r.id);
  }

  // a read due taken, once: its next time set (from now: a missed one is
  // not run over and over). false: another took it, or a report missed by
  // over LATE, skipped to its next time
  export function claim(cloud: { db: Database }, id: number, now = Date.now()): boolean {
    const row = cloud.db.query("select user, every, next from hooks where id = ? and kind = 'pull'").get(id) as any;
    if (row === null || row.next === null || row.next > now) {
      return false;
    }
    const every = JSON.parse(row.every) as Every;
    const next = Pulls.next(every, now, Remind.zone(cloud, String(row.user)));
    const took = cloud.db.query("update hooks set next = ? where id = ? and next = ?").run(next, id, row.next).changes === 1;
    return took && (every.kind === "every" || now - row.next <= LATE);
  }

  // The clock
  // ---------

  // every `tick`, the reads due of `mine` are taken and run, AT_ONCE at
  // a time; answers what stops it
  export function start(cloud: { db: Database }, mine: (user: string) => boolean, tick = TICK): () => void {
    let busy = false;
    const look = async () => {
      if (busy) {
        return;
      }
      busy = true;
      try {
        const now = Date.now();
        const taken = Pulls.due(cloud, now, mine).filter((id) => Pulls.claim(cloud, id, now));
        for (let i = 0; i < taken.length; i += AT_ONCE) {
          await Promise.all(taken.slice(i, i + AT_ONCE).map((id) => Pulls.run(cloud, id).catch((err: any) => console.error("pulls: " + id + ": " + (err?.stack ?? err)))));
        }
      } catch (err: any) {
        console.error("pulls: " + (err?.stack ?? err));
      } finally {
        busy = false;
      }
    };
    const timer = setInterval(look, tick);
    return () => clearInterval(timer);
  }

}

// Functions
// =========

function pulls_raw(cloud: { db: Database }, user: string, id: unknown): any {
  return cloud.db.query("select * from hooks where id = ? and user = ? and kind = 'pull'").get(Number(id) || 0, Number(user));
}

function pulls_row(row: any): Pull {
  return {
    id: row.id, user: String(row.user), name: row.name, note: row.note, mode: row.mode, url: Source.mask(row.url), host: Source.host(row.url),
    heads: Object.keys(pulls_heads(row)), every: JSON.parse(row.every), next: row.next ?? null, ran: row.ran ?? null, fails: row.fails,
    error: row.error ?? null, made: row.made, last: row.last ?? null, count: row.count,
  };
}

function pulls_heads(row: any): Record<string, string> {
  try {
    const heads = JSON.parse(row.heads ?? "{}");
    return heads !== null && typeof heads === "object" ? heads : {};
  } catch {
    return {};
  }
}

// the admin's fields checked (all: a new read, whose name, address and
// time must be there); or why not
function pulls_fields(x: Fields, all: boolean): { name?: string; note?: string; mode?: Mode; url?: string; headers?: Record<string, string>; every?: Every } | string {
  const out: { name?: string; note?: string; mode?: Mode; url?: string; headers?: Record<string, string>; every?: Every } = {};
  if (x.name !== undefined || all) {
    const name = typeof x.name === "string" ? x.name.toWellFormed().replace(/\s+/g, " ").trim() : "";
    if (name === "") {
      return "Dê um nome à busca (por exemplo, \"Vendas\").";
    }
    if (name.length > 60) {
      return "Nome longo demais: cabem 60 caracteres.";
    }
    out.name = name;
  }
  if (x.note !== undefined) {
    if (typeof x.note !== "string") {
      return "Envie o texto em \"note\".";
    }
    const note = x.note.toWellFormed().replace(/\r\n?/g, "\n").trim();
    if (note.length > 600) {
      return "Texto longo demais: cabem 600 caracteres.";
    }
    out.note = note;
  }
  if (x.mode !== undefined) {
    if (!["judge", "always", "night"].includes(x.mode as string)) {
      return "Modo inválido.";
    }
    out.mode = x.mode as Mode;
  }
  if (x.url !== undefined || all) {
    const text = typeof x.url === "string" ? x.url.trim() : "";
    let u: URL | null = null;
    try {
      u = new URL(text);
    } catch {}
    if (text === "" || text.length > LIMITS.url || /\s/.test(text) || u === null || (u.protocol !== "http:" && u.protocol !== "https:") || u.hostname === "") {
      return "Endereço inválido: use um endereço http:// ou https:// completo.";
    }
    out.url = u.href;
  }
  if (x.headers !== undefined) {
    if (x.headers !== null && (typeof x.headers !== "object" || Array.isArray(x.headers))) {
      return "Envie os cabeçalhos como nome e valor.";
    }
    const heads: Record<string, string> = {};
    for (const [name, value] of Object.entries((x.headers ?? {}) as object)) {
      const key = name.trim();
      if (!NAME.test(key) || BARRED.has(key.toLowerCase())) {
        return "Cabeçalho inválido: \"" + key.slice(0, 64) + "\".";
      }
      if (typeof value !== "string" || /[\r\n\0]/.test(value) || value.length > LIMITS.head) {
        return "Valor inválido no cabeçalho \"" + key + "\".";
      }
      heads[key] = value.trim();
    }
    if (Object.keys(heads).length > LIMITS.heads) {
      return "No máximo " + LIMITS.heads + " cabeçalhos.";
    }
    out.headers = heads;
  }
  if (x.every !== undefined || all) {
    const every = pulls_every(x.every);
    if (every === null) {
      return "Quando rodar: escolha a cada quantos minutos (de " + LIMITS.least + " min a 7 dias), ou um horário de todo dia, de um dia da semana ou de um dia do mês.";
    }
    out.every = every;
  }
  return out;
}

function pulls_every(x: any): Every | null {
  if (x === null || typeof x !== "object") {
    return null;
  }
  const at = typeof x.at === "string" && HOUR_AT.test(x.at) ? x.at : null;
  const n = Number(x.minutes ?? x.day);
  switch (x.kind) {
    case "every":
      return Number.isInteger(n) && n >= LIMITS.least && n <= LIMITS.most ? { kind: "every", minutes: n } : null;
    case "day":
      return at === null ? null : { kind: "day", at };
    case "week":
      return at === null || !Number.isInteger(n) || n < 0 || n > 6 ? null : { kind: "week", day: n, at };
    case "month":
      return at === null || !Number.isInteger(n) || n < 1 || n > 31 ? null : { kind: "month", day: n, at };
  }
  return null;
}

// what changed between two reads: lines gone (-) then lines come (+), a
// line counted as the same when only a time in it changed; "": nothing
function pulls_diff(before: string, after: string): string {
  const key = (line: string) => line.replace(TIMES, "#").trim();
  const counts = (lines: string[]) => {
    const n = new Map<string, number>();
    lines.forEach((l) => n.set(key(l), (n.get(key(l)) ?? 0) + 1));
    return n;
  };
  const a = before.split("\n").filter((l) => l.trim() !== "");
  const b = after.split("\n").filter((l) => l.trim() !== "");
  const left = (lines: string[], other: Map<string, number>) => lines.filter((l) => {
    const n = other.get(key(l)) ?? 0;
    if (n > 0) {
      other.set(key(l), n - 1);
      return false;
    }
    return true;
  });
  const gone = left(a, counts(b)).map((l) => "- " + l.trim());
  const come = left(b, counts(a)).map((l) => "+ " + l.trim());
  return pulls_cut([...gone, ...come].join("\n"), LIMITS.diff);
}

// text cut at a line end within `most` characters, saying so
function pulls_cut(text: string, most: number): string {
  if (text.length <= most) {
    return text;
  }
  let head = text.slice(0, most);
  const end = head.lastIndexOf("\n");
  if (end > most / 2) {
    head = head.slice(0, end);
  }
  return head + "\n(cut: " + (text.length - head.length) + " more characters)";
}
