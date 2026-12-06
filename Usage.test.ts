// Usage test
// ==========
// `bun test --isolate Usage.test.ts`. The gate and ledger (Usage.ts) on
// in-memory DBs with the members table as Access.ts makes it: BRT days
// and months; a grant's shape and its one row (exact columns, `via`,
// OpenRouter's cost); nothing billed for a request with no response;
// blocked and over-limit users refused (403, pt-BR), their chat's
// summaries let through, an import's held; the default limit; a month's
// turn and the admin's change lifting a held import; a gate read again
// a minute on. Then through the real Memory, AskAI and Agent against a
// fake Anthropic streaming usage: one row per request (a 429 before
// none), an over-limit user's chat tree completing while their import
// waits for the admin. Then the admin's aggregates on seeded rows.
// Timers run 1000 times fast where the vendor retries.

import { expect, setSystemTime, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-usage-");

process.env.UNII_DIR = DIR;

// a process reads Config once (maybe for another test)
const config = await import("./Config.ts");
config.KEYS.anthropic = "test";

const { Database } = await import("bun:sqlite");
const { Usage, BLOCKED, OVER, IMPORT_OVER, IMPORT_HELD, brt_day, brt_month, brt_next_month } = await import("./Usage.ts");
const { AskAI } = await import("./AskAI.ts");
const { Memory } = await import("./Memory.ts");
const { Price } = await import("./Price.ts");
const { BROKE } = await import("./View.ts");
const { MASTER } = await import("./Tools.ts");

// Fixtures
// ========

// Cloud.ts users; Access.SCHEMA's members (spec §4.1), as is
const USERS = "create table if not exists users (id integer primary key autoincrement, email text unique not null);";
const MEMBERS = `
create table if not exists members (
  user         integer primary key,   -- users.id
  name         text    not null default '',   -- display name ('' = use login)
  admin        integer not null default 0,
  blocked      integer not null default 0,
  limit_micros integer,               -- monthly cap, micro-USD; null = server default; -1 = unlimited
  note         text    not null default '',
  created      integer not null       -- ms UTC
);`;

const SHARE = { vendor: "claude-api" as const, model: "claude-opus-5-5", effort: "medium", speed: "slow", system: MASTER, searches: 0, server: "" };
const SONNET = { vendor: "claude-api" as const, model: "claude-sonnet-5-5", effort: "medium", speed: "slow" };
const COST = { input: 600, token: 1, exact: null };
const MAX = 128000;

const real = { setTimeout, setInterval, fetch, error: console.error };
const logged: string[] = [];

function db_with(file = ":memory:"): any {
  const db = new Database(file);
  db.exec(USERS + MEMBERS + Usage.SCHEMA);
  return db;
}

// the accounts Usage.open takes, `change` told
function setup(db = db_with()) {
  const changed: string[] = [];
  const cloud: any = { db, wal: "", change: (user: string) => changed.push(user), signed: () => {}, post: async () => null, waits: new Map() };
  return { db, cloud, changed, usage: Usage.open(cloud) };
}

function member(db: any, id: number, x: { blocked?: boolean; limit?: number | null } = {}): string {
  db.query("insert into users (id, email) values (?, ?)").run(id, "u" + id + "@x.com");
  db.query("insert into members (user, blocked, limit_micros, created) values (?, ?, ?, ?)").run(id, x.blocked ? 1 : 0, x.limit ?? null, Date.now());
  return String(id);
}

let dirs = 0;

// a payee whose memory is a real one (lift pumps it), or a stub
function payee(user: string, real_mem = false) {
  const p = {
    user,
    mem   : real_mem ? Memory.load(DIR + "/mem" + dirs++, () => SHARE) : ({ hold: [null, null] } as any),
    batch : () => null,
    told  : () => (p.tells += 1),
    rest  : () => (p.rests += 1),
    tells : 0,
    rests : 0,
  };
  return p;
}

function used(over: object = {}, run: object = SONNET): any {
  return { run, use: { ...Price.usage("slow"), input: 10, write: 20, read: 30, output: 100, ...over } };
}

function rows(db: any, user?: string): any[] {
  return user === undefined ? db.query("select * from usage order by id").all() : db.query("select * from usage where user = ? order by id").all(user);
}

function quiet<T>(go: () => T): T {
  console.error = (...args: unknown[]) => logged.push(args.join(" "));
  try {
    return go();
  } finally {
    console.error = real.error;
  }
}

// Time
// ====

test("BRT days and months turn at 03:00 UTC", () => {
  expect(brt_day(Date.parse("2026-12-01T02:59:59Z"))).toBe("2026-11-30");
  expect(brt_month(Date.parse("2026-12-01T02:59:59Z"))).toBe("2026-11");
  expect(brt_month(Date.parse("2026-12-01T03:00:00Z"))).toBe("2026-12");
  expect(brt_day(Date.parse("2027-01-01T02:30:00Z"))).toBe("2026-12-31");
  expect(brt_day(Date.parse("2028-02-29T12:00:00Z"))).toBe("2028-02-29");
  expect(new Date(brt_next_month(Date.parse("2026-11-30T23:00:00Z"))).toISOString()).toBe("2026-12-01T03:00:00.000Z");
  expect(new Date(brt_next_month(Date.parse("2026-12-31T23:00:00Z"))).toISOString()).toBe("2027-01-01T03:00:00.000Z");
  expect(new Date(brt_next_month(Date.parse("2027-01-01T02:00:00Z"))).toISOString()).toBe("2027-01-01T03:00:00.000Z");
});

// The gate
// ========

test("a grant lets the model write all; its end writes one row, exact", async () => {
  const { db, usage } = setup();
  const user = member(db, 1);
  const p = payee(user);
  const wallet = usage.wallet(p);
  expect(wallet.booked()).toBe(0);
  const grant: any = await wallet.pay!("chat", "42")(COST, MAX);
  expect(grant).toMatchObject({ max: MAX, cut: null });
  expect(wallet.booked()).toBe(1);
  const u = used({ searches: 1, speed: "fast" });
  const before = Date.now();
  grant.end(u);
  expect(wallet.booked()).toBe(0);
  grant.end(u);
  expect(p.rests).toBe(1);
  const got = rows(db);
  expect(got).toHaveLength(1);
  const { at, took, id, ...row } = got[0];
  expect(at).toBeGreaterThanOrEqual(before);
  expect(took).toBeGreaterThanOrEqual(0);
  expect(row).toEqual({
    day: brt_day(at), user: "1", kind: "chat", what: "42", via: "anthropic", vendor: "claude-api", model: "claude-sonnet-5-5", effort: "medium", speed: "fast",
    input_tokens: 10, cache_write: 20, cache_read: 30, output_tokens: 100, searches: 1, seconds: 0, micros: Price.cost("claude-sonnet-5-5", u.use), provider_micros: null,
  });
  expect(usage.quota(user)).toEqual({ month: brt_month(Date.now()), blocked: false, limit: null, spent: row.micros, pct: null });
});

test("OpenRouter's rows say so with its cost; a recording's say OpenAI", async () => {
  const { db, usage } = setup();
  const user = member(db, 1);
  const wallet = usage.wallet(payee(user));
  const a: any = await wallet.pay!("agent", "Ana")(COST, MAX);
  a.end(used({ via: "openrouter", cost: 0.0123 }));
  const v: any = await wallet.pay!("voice", "act1")({ input: 4500, token: 0, exact: null }, 0);
  expect(v).toMatchObject({ max: 0, cut: null });
  v.end({ run: { vendor: "openai-api", model: "gpt-transcribe", effort: "", speed: "slow" }, use: { ...Price.usage("slow"), seconds: 60 } });
  const o: any = await wallet.pay!("voice", "act2")({ input: 4500, token: 0, exact: null }, 0);
  o.end({ run: { vendor: "openai-api", model: "gpt-transcribe", effort: "", speed: "slow" }, use: { ...Price.usage("slow"), seconds: 30, via: "openrouter", cost: 0.00225 } });
  expect(rows(db).map((r) => [r.kind, r.via, r.model, r.micros, r.provider_micros, r.seconds])).toEqual([
    ["agent", "openrouter", "claude-sonnet-5-5", Price.cost("claude-sonnet-5-5", used().use), 12300, 0],
    ["voice", "openai", "gpt-transcribe", 4500, null, 60],
    ["voice", "openrouter", "gpt-transcribe", 2250, 2250, 30],
  ]);
});

test("a request with no response bills nothing, its booking let go", async () => {
  const { db, usage } = setup();
  const user = member(db, 1, { limit: 1000 });
  const p = payee(user);
  const wallet = usage.wallet(p);
  const g1: any = await wallet.pay!("chat", "1")(COST, MAX);
  const g2: any = await wallet.pay!("chat", "1")(COST, MAX);
  expect(wallet.booked()).toBe(2);
  expect(await wallet.pay!("chat", "1")(COST, MAX)).toBe(OVER);   // 1200 booked of 1000
  g1.end(null);
  g1.end(null);
  g2.end(null);
  expect(wallet.booked()).toBe(0);
  expect(p.rests).toBe(2);
  expect(rows(db)).toEqual([]);
  expect(await wallet.pay!("chat", "1")(COST, MAX)).toMatchObject({ max: MAX });
});

test("a blocked user's calls are refused but their chat's summaries; an import is held first", async () => {
  const { db, usage } = setup();
  const user = member(db, 3, { blocked: true });
  const p = payee(user);
  const wallet = usage.wallet(p);
  for (const kind of ["chat", "agent", "computer", "voice"] as const) {
    expect(await wallet.pay!(kind, "x")(COST, MAX)).toBe(BLOCKED);
  }
  expect(p.mem.hold[1]).toBeNull();
  const summary: any = await wallet.pay!("compactor", "0+1")(COST, MAX);
  expect(summary).toMatchObject({ max: MAX, cut: null });
  summary.end(used({}, { ...SONNET, model: "claude-haiku-5-5" }));
  expect(rows(db).map((r) => r.kind)).toEqual(["compactor"]);
  const held = wallet.pay!("import", "4+1")(COST, MAX);
  expect(p.mem.hold[1]).toBe(IMPORT_HELD);                       // set before the refusal resolves
  expect(p.tells).toBe(1);
  expect(await held).toBe(BLOCKED);
  expect(wallet.changed()).toBe(BLOCKED);
  expect(usage.refuse(user, 0)).toEqual({ error: BLOCKED, status: 403 });
  expect(usage.quota(user)).toMatchObject({ blocked: true, limit: null });
  expect(IMPORT_HELD).not.toBe(BROKE);
});

test("past the limit: OVER at 403; an import past it, IMPORT_OVER; none, never", async () => {
  const { db, usage } = setup();
  const user = member(db, 4, { limit: 1000 });
  const p = payee(user);
  const wallet = usage.wallet(p);
  Usage.record(db, { user, kind: "chat", what: "1", used: used(), micros: 400, took: 1 });
  await usage.balance(user);
  expect(usage.refuse(user, 0)).toBeNull();
  expect(usage.refuse(user, 0.0005)).toBeNull();
  expect(usage.refuse(user, 0.0007)).toEqual({ error: IMPORT_OVER, status: 403 });
  expect(usage.quota(user)).toEqual({ month: brt_month(Date.now()), blocked: false, limit: 1000, spent: 400, pct: 40 });
  Usage.record(db, { user, kind: "chat", what: "2", used: used(), micros: 600, took: 1 });
  expect(usage.refuse(user, 0)).toBeNull();                       // a minute stale yet
  await usage.balance(user);
  expect(usage.refuse(user, 0)).toEqual({ error: OVER, status: 403 });
  expect(usage.refuse(user, 1)).toEqual({ error: IMPORT_OVER, status: 403 });
  expect(await wallet.pay!("chat", "3")(COST, MAX)).toBe(OVER);
  expect(wallet.changed()).toBeNull();                            // the limit is soft: nothing running stops
  expect(await wallet.pay!("import", "0+1")(COST, MAX)).toBe(OVER);
  expect(p.mem.hold[1]).toBe(IMPORT_HELD);
  expect(usage.quota(user).pct).toBe(100);

  const free = member(db, 5, { limit: -1 });
  const none = member(db, 6);
  for (const who of [free, none, "u1"]) {
    Usage.record(db, { user: who, kind: "chat", what: "1", used: used(), micros: 1e9, took: 1 });
    expect(usage.refuse(who, 100)).toBeNull();
    expect(await usage.wallet(payee(who)).pay!("chat", "2")(COST, MAX)).toMatchObject({ max: MAX });
  }
  expect(usage.quota(free)).toMatchObject({ limit: null, pct: null, spent: 1e9 });
});

test("a model with no price is recorded at 0, never throwing", async () => {
  const { db, usage } = setup();
  const user = member(db, 1);
  const wallet = usage.wallet(payee(user));
  const grant: any = await wallet.pay!("chat", "1")(COST, MAX);
  quiet(() => grant.end(used({}, { ...SONNET, model: "mystery-9" })));
  expect(rows(db).map((r) => [r.model, r.micros])).toEqual([["mystery-9", 0]]);
  expect(logged.some((line) => line.includes("no price for mystery-9"))).toBe(true);
  expect(wallet.booked()).toBe(0);
});

test("a grant's end outlives its ledger failing", async () => {
  const { db, usage } = setup();
  const user = member(db, 1);
  const p = payee(user);
  const wallet = usage.wallet(p);
  const grant: any = await wallet.pay!("chat", "1")(COST, MAX);
  db.exec("drop table usage");
  expect(() => quiet(() => grant.end(used()))).not.toThrow();
  expect(wallet.booked()).toBe(0);
  expect(p.rests).toBe(1);
});

test("the month's turn lifts a held import and starts spending anew", async () => {
  const { db, usage } = setup();
  const user = member(db, 7, { limit: 1000 });
  const ticks: Array<() => void> = [];
  globalThis.setInterval = ((go: () => void) => (ticks.push(go), { unref: () => {} })) as any;
  try {
    setSystemTime(new Date("2026-12-01T02:50:00Z"));              // Nov 30, 23:50 in Brazil
    Usage.record(db, { user, kind: "chat", what: "1", used: used(), micros: 1000, took: 1 });
    usage.start(new Map([[user, { socks: new Set() }]]));
    const p = payee(user, true);
    const wallet = usage.wallet(p);
    expect(await wallet.pay!("import", "0+1")(COST, MAX)).toBe(OVER);
    expect(p.mem.hold[1]).toBe(IMPORT_HELD);
    ticks[0]();
    expect(p.mem.hold[1]).toBe(IMPORT_HELD);                     // still November
    setSystemTime(new Date("2026-12-01T03:10:00Z"));
    ticks[0]();
    expect(p.mem.hold[1]).toBeNull();
    expect(p.tells).toBe(2);
    expect(usage.quota(user)).toMatchObject({ month: "2026-12", spent: 0, pct: 0 });
    Memory.stop(p.mem);
  } finally {
    globalThis.setInterval = real.setInterval;
    setSystemTime();
  }
});

test("invalidate reads the gate again, tells the chat, lifts a held import", async () => {
  const { db, usage, changed } = setup();
  const user = member(db, 8, { blocked: true });
  const other = member(db, 9);
  usage.start(new Map([[user, { socks: new Set() }], [other, { socks: new Set() }]]));
  const p = payee(user, true);
  const wallet = usage.wallet(p);
  expect(await wallet.pay!("import", "0+1")(COST, MAX)).toBe(BLOCKED);
  expect(wallet.changed()).toBe(BLOCKED);
  db.query("update members set blocked = 0 where user = ?").run(8);
  expect(wallet.changed()).toBe(BLOCKED);                         // cached
  usage.invalidate(user);
  expect(changed).toEqual([user]);
  expect(wallet.changed()).toBeNull();
  expect(p.mem.hold[1]).toBeNull();
  db.query("update members set limit_micros = 0 where user = ?").run(8);
  usage.invalidate("12");                                         // not loaded here: not told
  expect(changed).toEqual([user]);
  usage.invalidate();
  expect(changed.slice(1).sort()).toEqual([user, other].sort());
  expect(usage.refuse(user, 0)).toEqual({ error: OVER, status: 403 });
  Memory.stop(p.mem);
});

test("a chat let go leaves nothing held: its payee goes, a loaded one's stays", async () => {
  const { db, usage } = setup();
  const gone = member(db, 30);
  const kept = member(db, 31, { blocked: true });
  const next = member(db, 32);
  const chats = new Map<string, { socks: Set<unknown> }>([[gone, { socks: new Set() }], [kept, { socks: new Set() }]]);
  const ticks: Array<() => void> = [];
  globalThis.setInterval = ((go: () => void) => (ticks.push(go), { unref: () => {} })) as any;
  try {
    usage.start(chats);
  } finally {
    globalThis.setInterval = real.setInterval;
  }
  // the chats open (Server.ts Chat.open): their payees, each a Memory
  const refs: Array<WeakRef<object>> = [];
  const open = (user: string) => {
    const p = payee(user);
    refs.push(new WeakRef(p.mem));
    usage.wallet(p);
  };
  open(gone);
  const p = payee(kept, true);
  const wallet = usage.wallet(p);
  expect(await wallet.pay!("import", "0+1")(COST, MAX)).toBe(BLOCKED);
  expect(p.mem.hold[1]).toBe(IMPORT_HELD);
  // one is let go (Chat.free), the tick prunes: its Memory is no one's
  chats.delete(gone);
  ticks[0]();
  Bun.gc(true);
  await Bun.sleep(0);
  Bun.gc(true);
  expect(refs[0].deref()).toBeUndefined();
  // a chat opening prunes too
  chats.set(next, { socks: new Set() });
  open(next);
  chats.delete(next);
  chats.set("33", { socks: new Set() });
  usage.wallet(payee("33"));
  Bun.gc(true);
  await Bun.sleep(0);
  Bun.gc(true);
  expect(refs[1].deref()).toBeUndefined();
  // the loaded one's payee stayed: the admin's unblock still lifts its import
  db.query("update members set blocked = 0 where user = ?").run(31);
  usage.invalidate(kept);
  expect(p.mem.hold[1]).toBeNull();
  Memory.stop(p.mem);
});

test("a gate is read again a minute on: another process's change lands", async () => {
  const file = DIR + "/two.db";
  const a = db_with(file);
  const b = new Database(file);
  const { usage } = setup(a);
  const user = member(a, 10);
  const wallet = usage.wallet(payee(user));
  const t0 = Date.parse("2026-12-15T15:00:00Z");
  try {
    setSystemTime(new Date(t0));
    expect(wallet.changed()).toBeNull();
    b.query("update members set blocked = 1 where user = 10").run();
    setSystemTime(new Date(t0 + 30e3));
    expect(wallet.changed()).toBeNull();
    setSystemTime(new Date(t0 + 61e3));
    expect(wallet.changed()).toBe(BLOCKED);
  } finally {
    setSystemTime();
    a.close();
    b.close();
  }
});

// Through the real loop
// =====================

const COUNT = 16;
const MSGS = Array.from({ length: COUNT }, (_, k) => ({ kind: "unii" as const, text: k + " " + "word ".repeat(200) }));
const TOLD = { input_tokens: 10, cache_creation_input_tokens: 20, cache_read_input_tokens: 30 };

let limited = 0;
let served = 0;

// a streamed answer telling its usage: input as it starts, output at
// its end
function answer(text: string): Response {
  const events = [
    { type: "message_start", message: { usage: TOLD } },
    { type: "content_block_start", index: 0, content_block: { type: "text", text: "" } },
    { type: "content_block_delta", index: 0, delta: { type: "text_delta", text } },
    { type: "content_block_stop", index: 0 },
    { type: "message_delta", delta: { stop_reason: "end_turn" }, usage: { output_tokens: 100 } },
    { type: "message_stop" },
  ];
  return new Response(events.map((ev) => "data: " + JSON.stringify(ev) + "\n\n").join(""));
}

async function vendor(_url: string, init: any): Promise<Response> {
  const content = JSON.parse(init.body).messages[0].content;
  const task: string = content[content.length - 1].text;
  if (limited > 0) {
    limited -= 1;
    return Response.json({ type: "error", error: { type: "rate_limit_error", message: "slow down" } }, { status: 429, headers: { "retry-after": "1" } });
  }
  served += 1;
  return answer("line for " + task.split("\n")[0]);
}

function sleep(ms: number): Promise<void> {
  return new Promise((ok) => real.setTimeout(ok, ms));
}

function nodes(mem: any): Array<string | null> {
  const out: Array<string | null> = [];
  for (let l = 0; 2 ** l <= COUNT; l++) {
    for (let i = 0; i < COUNT / 2 ** l; i++) {
      out.push(Memory.node(mem, { l, i }));
    }
  }
  return out;
}

async function built(mem: any): Promise<boolean> {
  for (let t = 0; t < 200 && nodes(mem).some((text) => text === null); t++) {
    await sleep(50);
  }
  return nodes(mem).every((text) => text !== null);
}

// runs `go` with timers 1000 times fast, the fake vendor, the log kept
async function fast(go: () => Promise<void>): Promise<void> {
  globalThis.setTimeout = ((go: () => void, ms = 0) => real.setTimeout(go, ms / 1000)) as any;
  globalThis.fetch = vendor as any;
  console.error = (...args: unknown[]) => logged.push(args.join(" "));
  logged.length = 0;
  served = 0;
  try {
    await go();
  } finally {
    Object.assign(globalThis, { setTimeout: real.setTimeout, fetch: real.fetch });
    console.error = real.error;
  }
}

test("a turn's request writes one row of the usage the API told", () => fast(async () => {
  const { db, usage } = setup();
  const user = member(db, 20);
  const wallet = usage.wallet(payee(user));
  const end = await AskAI.ask({ ...SHARE, blocks: [{ text: "hi", mark: true }], bill: wallet.pay!("chat", "0") }, () => {}).done;
  expect(end.ok).toBe(true);
  const got = rows(db);
  expect(got.map((r) => [r.kind, r.what, r.model, r.via, r.input_tokens, r.cache_write, r.cache_read, r.output_tokens])).toEqual([["chat", "0", "claude-opus-5-5", "anthropic", 10, 20, 30, 100]]);
  expect(got[0].micros).toBe(Price.cost("claude-opus-5-5", { ...Price.usage("slow"), input: 10, write: 20, read: 30, output: 100 }));
  expect(wallet.booked()).toBe(0);
}));

test("a rate limit, then an answer: one row", () => fast(async () => {
  const { db, usage } = setup();
  const user = member(db, 21);
  const wallet = usage.wallet(payee(user));
  limited = 1;
  const end = await AskAI.ask({ ...SHARE, blocks: [{ text: "hi", mark: true }], bill: wallet.pay!("chat", "0") }, () => {}).done;
  expect(end.ok).toBe(true);
  expect(limited).toBe(0);
  expect(rows(db)).toHaveLength(1);
  expect(wallet.booked()).toBe(0);
}));

test("over the limit: no turn, the chat's tree completes, an import waits for the admin", () => fast(async () => {
  const { db, usage } = setup();
  const user = member(db, 22, { limit: 0 });
  usage.start(new Map([[user, { socks: new Set() }]]));
  const p = payee(user, true);
  const wallet = usage.wallet(p);
  const turn = await AskAI.ask({ ...SHARE, blocks: [{ text: "hi", mark: true }], bill: wallet.pay!("chat", "0") }, () => {}).done;
  expect(turn).toMatchObject({ ok: false, stop: "lost", text: OVER });
  expect(served).toBe(0);

  p.mem.pay = wallet.pay;
  Memory.push(p.mem, MSGS);
  expect(await built(p.mem)).toBe(true);
  expect(await Memory.settle(p.mem, p.mem.count, new AbortController().signal)).toBeNull();
  const chat = rows(db, user);
  expect(chat.length).toBe(served);
  expect(chat.length).toBeGreaterThan(0);
  expect(new Set(chat.map((r) => r.kind))).toEqual(new Set(["compactor"]));
  expect(chat.every((r) => r.model === "claude-haiku-5-5" && r.output_tokens === 100 && r.micros > 0)).toBe(true);
  expect(usage.quota(user).spent).toBe(chat.reduce((n, r) => n + r.micros, 0));
  Memory.stop(p.mem);

  const q = payee(user, true);
  const imports = usage.wallet(q);
  q.mem.pay = imports.pay;
  q.mem.hold[1] = null;
  Memory.push(q.mem, MSGS.map((msg) => ({ ...msg, imported: true })));
  await sleep(200);
  expect(q.mem.hold[1]).toBe(IMPORT_HELD);
  expect(nodes(q.mem).every((text) => text === null)).toBe(true);
  expect(rows(db, user).length).toBe(chat.length);

  db.query("update members set limit_micros = -1 where user = ?").run(22);
  usage.invalidate(user);
  expect(q.mem.hold[1]).toBeNull();
  expect(await built(q.mem)).toBe(true);
  expect(rows(db, user).filter((r) => r.kind === "import").length).toBeGreaterThan(0);
  expect(imports.booked()).toBe(0);
  Memory.stop(q.mem);
}));

// Aggregates
// ==========

test("the admin's aggregates over seeded rows", () => {
  const db = db_with();
  for (const id of [1, 2, 3, 4]) {
    db.query("insert into users (id, email) values (?, ?)").run(id, "u" + id + "@x.com");
  }
  const at = (day: string) => Date.parse(day + "T15:00:00Z");
  const seed = (user: string, day: string, kind: any, run: object, micros: number, over: object = {}, what = "1") =>
    Usage.record(db, { user, kind, what, used: { run, use: { ...Price.usage("slow"), ...over } } as any, micros, took: 100, at: at(day) });
  const OPUS = { ...SONNET, model: "claude-opus-5-5" };
  const HAIKU = { ...SONNET, model: "claude-haiku-5-5" };
  const VOICE = { vendor: "openai-api", model: "gpt-transcribe", effort: "", speed: "slow" };
  seed("1", "2026-12-10", "chat", SONNET, 100, { input: 10, write: 20, read: 30, output: 5 }, "=1+1, \"x\"");
  seed("1", "2026-12-09", "compactor", HAIKU, 10);
  seed("1", "2026-11-20", "chat", OPUS, 1000);
  seed("2", "2026-12-04", "agent", OPUS, 200, { via: "openrouter", cost: 0.00025 });
  seed("2", "2026-12-03", "voice", VOICE, 50, { seconds: 60 });
  seed("3", "2026-11-30", "chat", SONNET, 300);
  seed("3", "2026-12-01", "import", HAIKU, 20);
  seed("9", "2026-12-02", "chat", SONNET, 5);                    // a user since deleted
  const now = Date.parse("2026-12-10T18:00:00Z");

  expect(Usage.totals(db, "2026-12-01")).toEqual({ micros: 385, provider_micros: 250, requests: 6, users: 4, input: 10, cache_write: 20, cache_read: 30, output: 5, searches: 0, seconds: 60 });
  expect(Usage.totals(db, "2026-11-01", "2026-12-01")).toMatchObject({ micros: 1300, requests: 2, users: 2 });
  expect(Usage.totals(db, "2026-12-01", undefined, "1")).toMatchObject({ micros: 110, requests: 2, users: 1 });
  expect(Usage.totals(db, "2030-01-01")).toEqual(Usage.zero());

  expect(Usage.by_kind(db, "2026-12-01").map((r) => [r.kind, r.micros, r.requests])).toEqual([["agent", 200, 1], ["chat", 105, 2], ["voice", 50, 1], ["import", 20, 1], ["compactor", 10, 1]]);
  expect(Usage.by_kind(db, "2026-11-01", "3").map((r) => [r.kind, r.micros])).toEqual([["chat", 300], ["import", 20]]);
  expect(Usage.by_model(db, "2026-12-01").map((r) => [r.via, r.model, r.micros, r.requests, r.avg_ms])).toEqual([
    ["openrouter", "claude-opus-5-5", 200, 1, 100],
    ["anthropic", "claude-sonnet-5-5", 105, 2, 100],
    ["openai", "gpt-transcribe", 50, 1, 100],
    ["anthropic", "claude-haiku-5-5", 30, 2, 100],
  ]);

  const days = Usage.series(db, 10, undefined, now);
  expect(days.map((d) => d.day)).toEqual(Array.from({ length: 10 }, (_, k) => "2026-12-" + String(k + 1).padStart(2, "0")));
  expect(days.map((d) => d.micros)).toEqual([20, 5, 50, 200, 0, 0, 0, 0, 10, 100]);
  expect(days[5]).toEqual({ day: "2026-12-06", ...Usage.zero() });
  expect(Usage.series(db, 3, "1", now).map((d) => [d.day, d.micros])).toEqual([["2026-12-08", 0], ["2026-12-09", 10], ["2026-12-10", 100]]);

  expect(Usage.users(db, now)).toEqual([
    { id: "2", today_micros: 0,   week_micros: 200, month_micros: 250, month_requests: 2, last_at: at("2026-12-04") },
    { id: "1", today_micros: 100, week_micros: 110, month_micros: 110, month_requests: 2, last_at: at("2026-12-10") },
    { id: "3", today_micros: 0,   week_micros: 0,   month_micros: 20,  month_requests: 1, last_at: at("2026-12-01") },
    { id: "4", today_micros: 0,   week_micros: 0,   month_micros: 0,   month_requests: 0, last_at: null },
  ]);
  expect(Usage.top(db, "2026-11-01", 2)).toEqual([{ user: "1", micros: 1110 }, { user: "3", micros: 320 }]);
  expect(Usage.cache_ratio(db, "2026-12-01")).toBe(0.5);
  expect(Usage.cache_ratio(db, "2030-01-01")).toBeNull();

  const csv = Usage.csv(db, "2026-12").split("\r\n");
  expect(csv[0]).toBe("id,at,day,user,login,kind,what,via,vendor,model,effort,speed,input_tokens,cache_write,cache_read,output_tokens,searches,seconds,micros,provider_micros,took");
  expect(csv).toHaveLength(1 + 6 + 1);
  expect(csv[1]).toStartWith("7,2026-12-01T15:00:00.000Z,2026-12-01,3,u3@x.com,import,1,anthropic,claude-api,claude-haiku-5-5,");
  expect(csv.find((line) => line.includes(",9,"))).toContain(",9,,chat,");
  expect(csv[6]).toContain(",1,u1@x.com,chat,\"'=1+1, \"\"x\"\"\",anthropic,");
  expect(csv[4]).toContain(",openrouter,claude-api,claude-opus-5-5,medium,slow,0,0,0,0,0,0,200,250,100");
  expect(Usage.csv(db, "2026-11").split("\r\n")).toHaveLength(1 + 2 + 1);
  expect(Usage.csv(db, "2026-13")).toBe(csv[0] + "\r\n");
});

// Settings
// ========

// last: Settings is attached once per process
test("the default limit is the server's (Settings), a member's own over it", async () => {
  const { db, usage } = setup();
  const user = member(db, 11);
  const own = member(db, 12, { limit: -1 });
  const capped = member(db, 13, { limit: 2000 });
  const { Settings } = await import("./Settings.ts");
  db.exec(Settings.SCHEMA);
  Settings.attach(db);
  expect(Settings.set({ "limit.default_micros": "500" }, "")).toBeNull();
  for (const who of [user, own, capped]) {
    Usage.record(db, { user: who, kind: "chat", what: "1", used: used(), micros: 700, took: 1 });
  }
  expect(usage.quota(user)).toMatchObject({ limit: 500, pct: 140 });
  expect(usage.refuse(user, 0)).toEqual({ error: OVER, status: 403 });
  expect(usage.quota(own)).toMatchObject({ limit: null });
  expect(usage.refuse(own, 0)).toBeNull();
  expect(usage.quota(capped)).toMatchObject({ limit: 2000, pct: 35 });
  expect(Settings.set({ "limit.default_micros": "-1" }, "")).toBeNull();
  usage.invalidate();
  expect(usage.quota(user)).toMatchObject({ limit: null, pct: null });
});
