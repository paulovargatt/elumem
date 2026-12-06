// Usage
// =====
// What Elumem's users spend, and whether they may: the wallet, refuse and
// balance half of its billing (Elumem.ts composes it in the Billing.ts
// shape). Nobody pays and no client sees money (bills false), but every
// paid request passes a payer, so it ends with Grant.end(Used), and is
// written to the `usage` ledger in cloud.db at its list price then
// (Price.cost; history is never repriced; OpenRouter's own cost beside
// it, when told). A user the admin blocked, or past their monthly limit
// (members.limit_micros, else the server's default: Settings), is refused
// in pt-BR with 403, never 402 (the web would offer a top-up), never
// told an amount. Months and days are America/Sao_Paulo's (UTC-3, no DST
// since 2019), kept as text (`day`) so a month is a range of an index.
//
// A user's gate is per process, read again as its month turns, once a
// minute old (another process wrote) and when told (balance, invalidate).
// It books each request's input estimate (`inflight`) till it ends, so
// the limit is soft (a request let through finishes; the next is refused)
// and a block hard (changed(): the chat's turn and agents stop at once).
// The chat's own summaries are never refused: holding them would fail
// every turn till released, and they are bounded (no message gets in
// meanwhile); they are recorded and counted all the same. An import's are
// held (mem.hold[1]) and go on as the month turns or the admin lifts it
// (invalidate), if its chat is loaded here (else as it loads: Server.ts).
// What a chat let go leaves (its payee, which holds its Memory and chat;
// an idle gate) goes as the next chat opens and every 10 minutes.
//
// Its aggregates (totals, by kind, by model, a day series, users, top,
// cache ratio, a month's CSV) are the admin's (Admin.ts) and the app's.

import type { Database } from "bun:sqlite";
import type { Bill, Grant, Pay, Served, Used } from "./AskAI.ts";
import type { Payee, Wallet } from "./Billing.ts";
import type { Accounts, Quota, UsageCtl } from "./Elumem.ts";
import { Memory } from "./Memory.ts";
import { Price } from "./Price.ts";
import type { UsageX } from "./Provider.ts";
import { Settings } from "./Settings.ts";
import type { Answer } from "./View.ts";

// Types
// =====

// a user's gate as last read: the BRT month it is of, micro-USD spent in
// it (ledger), the limit (null: none), blocked, micro-USD booked by their
// requests running (cost.input), when it was read
export type Gate = { month: string; spent: number; limit: number | null; blocked: boolean; inflight: number; read_at: number };

// a ledger row to write: whose, what it served, what it ran on and used,
// its price (micro-USD), ms from grant to end; at: when (now)
export type Row = { user: string; kind: Served; what: string; used: Used; micros: number; took: number; at?: number };

// sums of ledger rows (micro-USD, tokens, seconds), their count, users
export type Totals = { micros: number; provider_micros: number; requests: number; users: number; input: number; cache_write: number; cache_read: number; output: number; searches: number; seconds: number };

// Constants
// =========

export const BLOCKED     = "Seu acesso ao Elumem está bloqueado. Fale com o administrador.";
export const OVER        = "Você chegou ao limite de uso deste mês. Ele renova no dia 1º; se precisar antes, fale com o administrador.";
export const IMPORT_OVER = "Essa importação passaria do seu limite de uso deste mês. Fale com o administrador para aumentar o limite.";
export const IMPORT_HELD = "Importação pausada: limite de uso do mês atingido.";   // never View.BROKE: the web would ask for money

// America/Sao_Paulo's offset (ms); a gate's age past which it is read
// again; how often the month is checked (a timeout of a month would
// overflow: past 2^31-1 ms it fires at once)
const BRT   = -3 * 3600e3;
const STALE = 60e3;
const TICK  = 10 * 60e3;

const DAY = 864e5;

// a row of Totals, as SQL over `usage`
const SUMS = `coalesce(sum(micros), 0) micros, coalesce(sum(provider_micros), 0) provider_micros,
  count(*) requests, count(distinct user) users,
  coalesce(sum(input_tokens), 0) input, coalesce(sum(cache_write), 0) cache_write,
  coalesce(sum(cache_read), 0) cache_read, coalesce(sum(output_tokens), 0) output,
  coalesce(sum(searches), 0) searches, coalesce(sum(seconds), 0) seconds`;

const COLUMNS = ["id", "at", "day", "user", "login", "kind", "what", "via", "vendor", "model", "effort", "speed", "input_tokens", "cache_write", "cache_read", "output_tokens", "searches", "seconds", "micros", "provider_micros", "took"];

// Time
// ====

// 'YYYY-MM-DD' / 'YYYY-MM' as seen in Brazil
export function brt_day(ms: number): string {
  return new Date(ms + BRT).toISOString().slice(0, 10);
}

export function brt_month(ms: number): string {
  return brt_day(ms).slice(0, 7);
}

// the first ms of the next BRT month (03:00Z on the 1st)
export function brt_next_month(ms: number): number {
  const d = new Date(ms + BRT);
  return Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 1, 1) - BRT;
}

// Usage
// =====

export namespace Usage {

  // the ledger: one row per paid request that got a response (Grant.end
  // with a Used); Elumem.migrate runs it
  export const SCHEMA = `
create table if not exists usage (
  id              integer primary key autoincrement,
  at              integer not null,
  day             text    not null,
  user            text    not null,
  kind            text    not null,
  what            text    not null,
  via             text    not null,
  vendor          text    not null,
  model           text    not null,
  effort          text    not null,
  speed           text    not null,
  input_tokens    integer not null,
  cache_write     integer not null,
  cache_read      integer not null,
  output_tokens   integer not null,
  searches        integer not null,
  seconds         real    not null,
  micros          integer not null,
  provider_micros integer,
  took            integer not null
);
create index if not exists usage_user_day on usage (user, day);
create index if not exists usage_day on usage (day);
`;

  // the gate of a process: its users' gates, the last wallet's payee of
  // each (Server.ts Chat.open), the chats loaded here (start)
  export function open(cloud: Accounts): UsageCtl {
    const gates  = new Map<string, Gate>();
    const payees = new Map<string, Payee>();
    let loaded: Map<string, unknown> = new Map();
    let timer: ReturnType<typeof setInterval> | null = null;

    // a user's gate, read again if new, of a month gone or stale; what
    // their running requests booked carries over
    const gate = (user: string): Gate => {
      const now = Date.now();
      const month = brt_month(now);
      const g = gates.get(user);
      if (g !== undefined && g.month === month && now - g.read_at <= STALE) {
        return g;
      }
      const fresh = Usage.read(cloud.db, user, month, g?.inflight ?? 0);
      gates.set(user, fresh);
      return fresh;
    };

    // a gate read again at its next use, keeping what is booked
    const forget = (user: string): void => {
      const g = gates.get(user);
      if (g !== undefined) {
        g.read_at = -Infinity;
      }
    };

    // why `user` may not spend `more` micro-USD more now (null: may)
    const why = (user: string, more: number): string | null => {
      const g = gate(user);
      if (g.blocked) {
        return BLOCKED;
      }
      if (g.limit === null) {
        return null;
      }
      const used = g.spent + g.inflight;
      if (used >= g.limit) {
        return more > 0 ? IMPORT_OVER : OVER;
      }
      return more > 0 && used + more > g.limit ? IMPORT_OVER : null;
    };

    // an import held for the limit goes on, if its chat is loaded here
    // and the user may spend now
    const lift = (user: string): void => {
      const p = payees.get(user);
      if (p === undefined || !loaded.has(user) || p.mem.hold[1] !== IMPORT_HELD || why(user, 0) !== null) {
        return;
      }
      p.mem.hold[1] = null;
      Memory.pump(p.mem);
      p.told();
    };

    // what users whose chat was let go leave: their payee (it holds their
    // Memory and, by its closures, the whole chat) and a gate with
    // nothing booked; a gate is read again when next asked
    const prune = (now = Date.now()): void => {
      for (const user of payees.keys()) {
        if (!loaded.has(user)) {
          payees.delete(user);
        }
      }
      for (const [user, g] of gates) {
        if (!loaded.has(user) && g.inflight <= 0 && now - g.read_at > STALE) {
          gates.delete(user);
        }
      }
    };

    // a chat's wallet: every request paid, its count open booked (a
    // chat opens whole, with no await: Server.ts Chat.open, so the new
    // payee is loaded before any prune)
    const wallet = (payee: Payee): Wallet => {
      prune();
      payees.set(payee.user, payee);
      let open = 0;
      const pay: Pay = (kind: Served, what: string): Bill => async (cost, cap) => {
        const user = payee.user;
        const no = kind === "compactor" ? null : why(user, 0);
        if (no !== null) {
          if (kind === "import") {
            payee.mem.hold[1] = IMPORT_HELD;           // before the refusal: Memory.build throws, its job pumps
            payee.told();
          }
          return no;
        }
        const booked = Math.max(0, cost.input) || 0;   // never cost.exact(): a count_tokens call, with the active key
        const t0 = Date.now();
        gate(user).inflight += booked;
        open += 1;
        let done = false;
        // never throws: a throw would fail the user's call (Agent.send)
        const end = (used: Used | null): void => {
          if (done) {
            return;
          }
          done = true;
          open -= 1;
          try {
            const g = gate(user);                      // read before the row is: it adds the row once
            g.inflight = Math.max(0, g.inflight - booked);
            if (used !== null) {
              const micros = Usage.price(used);
              Usage.record(cloud.db, { user, kind, what, used, micros, took: Date.now() - t0 });
              g.spent += micros;
            }
          } catch (err: any) {
            console.error("usage: " + user + " " + kind + ": " + (err?.message ?? err));
          }
          try {
            payee.rest();
          } catch (err: any) {
            console.error("usage: " + user + " rest: " + (err?.message ?? err));
          }
        };
        const grant: Grant = { max: cap, cut: null, end };
        return grant;
      };
      return {
        pay,
        booked  : () => open,
        changed : () => (gate(payee.user).blocked ? BLOCKED : null),
      };
    };

    return {
      wallet,
      refuse  : (user: string, usd: number): Answer | null => {
        const no = why(user, Math.ceil(Math.max(0, usd) * 1e6));
        return no === null ? null : { error: no, status: 403 };
      },
      balance : async (user: string): Promise<void> => {
        forget(user);
        gate(user);
      },
      start   : (chats) => {
        loaded = chats;
        let month = brt_month(Date.now());
        if (timer !== null) {
          clearInterval(timer);
        }
        timer = setInterval(() => {
          try {
            const now = brt_month(Date.now());
            if (now !== month) {
              month = now;
              gates.forEach((_, user) => forget(user));
              payees.forEach((_, user) => lift(user));
            }
            prune();
          } catch (err: any) {
            console.error("usage: month: " + (err?.message ?? err));
          }
        }, TICK);
        timer.unref();
      },
      invalidate : (user?: string): void => {
        const users = user !== undefined ? [user] : [...new Set([...gates.keys(), ...payees.keys(), ...loaded.keys()])];
        for (const u of users) {
          forget(u);
          lift(u);
          if (loaded.has(u)) {
            cloud.change(u);
          }
        }
      },
      quota   : (user: string): Quota => {
        const g = gate(user);
        const pct = g.limit === null ? null : g.limit <= 0 ? 100 : Math.round((100 * g.spent) / g.limit);
        return { month: g.month, blocked: g.blocked, limit: g.limit, spent: g.spent, pct };
      },
    };
  }

  // a user's gate from the db: their member row (none: not blocked, the
  // default limit), what the ledger has of them since the month began;
  // a read failing logs and lets them through
  export function read(db: Database, user: string, month: string, inflight: number): Gate {
    let row: { blocked: number; limit_micros: number | null } | null = null;
    let spent = 0;
    try {
      row = db.query("select blocked, limit_micros from members where user = ?").get(user) as typeof row;
    } catch (err: any) {
      console.error("usage: members: " + (err?.message ?? err));
    }
    try {
      spent = (db.query("select coalesce(sum(micros), 0) s from usage where user = ? and day >= ?").get(user, month + "-01") as { s: number }).s;
    } catch (err: any) {
      console.error("usage: ledger: " + (err?.message ?? err));
    }
    const own = row?.limit_micros ?? null;
    const limit = own !== null ? own : Usage.default_limit();
    return { month, spent, limit: limit === null || limit < 0 ? null : limit, blocked: row?.blocked === 1, inflight, read_at: Date.now() };
  }

  // the server's default monthly limit (micro-USD; null: none)
  export function default_limit(): number | null {
    const limit = Settings.get().limit;
    return limit === null || limit < 0 ? null : limit;
  }

  // what a request used costs at list prices (micro-USD); 0 if its model
  // has none (logged)
  export function price(used: Used): number {
    try {
      const micros = Price.cost(used.run.model, used.use);
      return Number.isFinite(micros) ? micros : 0;
    } catch (err: any) {
      console.error("usage: " + (err?.message ?? err) + "; recorded at 0");
      return 0;
    }
  }

  // a ledger row: where it went (OpenRouter, OpenAI, else Anthropic), and
  // OpenRouter's own cost of it when told
  export function record(db: Database, r: Row): void {
    const at = r.at ?? Date.now();
    const { run, use } = r.used;
    const x = use as UsageX;
    const via = x.via ?? (run.vendor === "openai-api" ? "openai" : "anthropic");
    const provider = typeof x.cost === "number" && Number.isFinite(x.cost) ? Math.round(x.cost * 1e6) : null;
    db.query(`insert into usage (at, day, user, kind, what, via, vendor, model, effort, speed,
      input_tokens, cache_write, cache_read, output_tokens, searches, seconds, micros, provider_micros, took)
      values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`).run(
      at, brt_day(at), r.user, r.kind, r.what, via, run.vendor, run.model, run.effort, use.speed,
      use.input, use.write, use.read, use.output, use.searches, use.seconds, r.micros, provider, r.took);
  }

  // Aggregates
  // ----------
  // `since` / `until`: BRT days ('YYYY-MM-DD'), `until` excluded

  export function totals(db: Database, since: string, until?: string, user?: string): Totals {
    const [where, args] = Usage.where(since, until, user);
    return db.query("select " + SUMS + " from usage " + where).get(...args) as Totals;
  }

  export function by_kind(db: Database, since: string, user?: string): Array<{ kind: string } & Totals> {
    const [where, args] = Usage.where(since, undefined, user);
    return db.query("select kind, " + SUMS + " from usage " + where + " group by kind order by micros desc, kind").all(...args) as Array<{ kind: string } & Totals>;
  }

  export function by_model(db: Database, since: string, user?: string): Array<{ via: string; model: string; avg_ms: number } & Totals> {
    const [where, args] = Usage.where(since, undefined, user);
    const sql = "select via, model, coalesce(avg(took), 0) avg_ms, " + SUMS + " from usage " + where + " group by via, model order by micros desc, via, model";
    return db.query(sql).all(...args) as Array<{ via: string; model: string; avg_ms: number } & Totals>;
  }

  // the last `days` BRT days to today, oldest first, a day without rows
  // all zeros
  export function series(db: Database, days: number, user?: string, now = Date.now()): Array<{ day: string } & Totals> {
    const list = Array.from({ length: Math.max(0, days) }, (_, k) => brt_day(now - (days - 1 - k) * DAY));
    if (list.length === 0) {
      return [];
    }
    const [where, args] = Usage.where(list[0], undefined, user);
    const rows = db.query("select day, " + SUMS + " from usage " + where + " group by day").all(...args) as Array<{ day: string } & Totals>;
    const by = new Map(rows.map((row) => [row.day, row]));
    return list.map((day) => by.get(day) ?? { day, ...Usage.zero() });
  }

  // every account (users), with or without rows: spent today, in the
  // week (today and the 6 days before), in the month; the month's
  // requests; its last row's time
  export function users(db: Database, now = Date.now()): Array<{ id: string; today_micros: number; week_micros: number; month_micros: number; month_requests: number; last_at: number | null }> {
    const today = brt_day(now);
    const week  = brt_day(now - 6 * DAY);
    const month = brt_month(now) + "-01";
    const from  = week < month ? week : month;
    return db.query(`select cast(u.id as text) id,
        coalesce(sum(case when g.day = ? then g.micros end), 0) today_micros,
        coalesce(sum(case when g.day >= ? then g.micros end), 0) week_micros,
        coalesce(sum(case when g.day >= ? then g.micros end), 0) month_micros,
        coalesce(sum(case when g.day >= ? then 1 end), 0) month_requests,
        (select max(x.at) from usage x where x.user = cast(u.id as text)) last_at
      from users u left join usage g on g.user = cast(u.id as text) and g.day >= ?
      group by u.id order by month_micros desc, u.id`).all(today, week, month, month, from) as any;
  }

  export function top(db: Database, since: string, n: number): Array<{ user: string; micros: number }> {
    return db.query("select user, sum(micros) micros from usage where day >= ? group by user order by micros desc, user limit ?").all(since, Math.max(0, n)) as Array<{ user: string; micros: number }>;
  }

  // of the input tokens since, the share read from the cache (null: none)
  export function cache_ratio(db: Database, since: string): number | null {
    const row = db.query("select sum(cache_read) * 1.0 / nullif(sum(input_tokens + cache_write + cache_read), 0) r from usage where day >= ?").get(since) as { r: number | null };
    return row.r ?? null;
  }

  // a BRT month's rows ('YYYY-MM'; else none) as CSV (RFC 4180), oldest
  // first, `at` in ISO UTC, with the account's login
  export function csv(db: Database, month: string): string {
    const lines = [COLUMNS.join(",")];
    const m = /^(\d{4})-(\d{2})$/.exec(month);
    if (m !== null && Number(m[2]) >= 1 && Number(m[2]) <= 12) {
      const next = Number(m[2]) === 12 ? Number(m[1]) + 1 + "-01" : m[1] + "-" + String(Number(m[2]) + 1).padStart(2, "0");
      const rows = db.query(`select g.*, coalesce(u.email, '') login from usage g left join users u on cast(u.id as text) = g.user
        where g.day >= ? and g.day < ? order by g.at, g.id`).all(month + "-01", next + "-01") as any[];
      for (const row of rows) {
        lines.push(COLUMNS.map((col) => Usage.cell(col === "at" ? new Date(row.at).toISOString() : row[col])).join(","));
      }
    }
    return lines.join("\r\n") + "\r\n";
  }

  // a CSV field: quoted when it must be; text a spreadsheet would run as
  // a formula, quoted as text
  export function cell(value: unknown): string {
    if (value === null || value === undefined) {
      return "";
    }
    if (typeof value === "number") {
      return String(value);
    }
    const text = /^[=+\-@\t\r]/.test(String(value)) ? "'" + String(value) : String(value);
    return /[",\r\n]/.test(text) ? '"' + text.replace(/"/g, '""') + '"' : text;
  }

  export function where(since: string, until?: string, user?: string): [string, Array<string>] {
    const parts = ["day >= ?"];
    const args = [since];
    if (until !== undefined) {
      parts.push("day < ?");
      args.push(until);
    }
    if (user !== undefined) {
      parts.push("user = ?");
      args.push(user);
    }
    return ["where " + parts.join(" and "), args];
  }

  export function zero(): Totals {
    return { micros: 0, provider_micros: 0, requests: 0, users: 0, input: 0, cache_write: 0, cache_read: 0, output: 0, searches: 0, seconds: 0 };
  }

}
