// Admin test
// ==========
// `bun test --isolate Admin.test.ts`. On one cloud.db opened as the
// server opens it (Cloud.open, so Elumem's billing and tables), the
// admin's routes called as Elumem calls them (Admin.http, with a fake
// context that records what the gate is told and holds fake sockets),
// and end to end (Cloud.http, through Elumem's billing): the guard (signed
// out 401, not an admin 403, a demotion at once), the page (no-store);
// a user made, their code redeemed; a block told to the gate and seen by
// /api/app; a revoke closing the sockets of its sessions; a delete held
// while the chat is loaded, then done (folder gone, ledger kept); a
// user's id in the path canonical (a padded one is no route); the
// settings never showing a secret, their errors passed on; mutations
// JSON only; the log without secrets; overview, users, a user's detail,
// the CSV; the provider test, the push files and test.

import { afterAll, expect, test } from "bun:test";
import * as crypto from "node:crypto";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-admin-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;
delete process.env.ANTHROPIC_API_KEY;
delete process.env.OPENROUTER_API_KEY;
delete process.env.OPENAI_API_KEY;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Admin } = await import("./Admin.ts");
const { Brief } = await import("./Brief.ts");
const { Usage, brt_day, brt_month } = await import("./Usage.ts");
const { Price } = await import("./Price.ts");
const { Provider } = await import("./Provider.ts");
const { Push } = await import("./Push.ts");
const config = await import("./Config.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);
const db = cloud.db;

afterAll(() => {
  db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const SITE = "http://127.0.0.1";

// what the gate was told (invalidate's argument, or "*" for all)
const told: string[] = [];
const ctx = {
  usage : { invalidate: (user?: string) => told.push(user ?? "*") } as any,
  chats : new Map<string, { socks: Set<unknown> }>(),
};

// a fake socket of a session (its hash), and how it was closed
type Fake = { data: { who: string }; closed: [number, string] | null; close: (code: number, reason: string) => void };
function sock(token: string): Fake {
  const s: Fake = { data: { who: Cloud.hash(token) }, closed: null, close: (code, reason) => (s.closed = [code, reason]) };
  return s;
}

// a member made, a session of theirs
function made(login: string, x: { admin?: boolean; limit_micros?: number | null } = {}): string {
  const m = Access.create(cloud, { login, ...x });
  if ("error" in m) {
    throw new Error(m.error);
  }
  return m.id;
}

function session(id: string): string {
  return Cloud.session(cloud, { id, name: Access.member(cloud, id)!.login });
}

function request(token: string | null, method: string, path: string, body?: unknown, type = "application/json"): Request {
  const headers: Record<string, string> = {};
  if (token !== null) {
    headers.authorization = "Bearer " + token;
  }
  if (body !== undefined) {
    headers["content-type"] = type;
  }
  return new Request(SITE + path, { method, headers, body: body === undefined ? undefined : typeof body === "string" ? body : JSON.stringify(body) });
}

// a call as Elumem makes it, with the fake context
async function call(token: string | null, method: string, path: string, body?: unknown, type?: string): Promise<Response> {
  const req = request(token, method, path, body, type);
  const res = await Admin.http(cloud, req, Cloud.who(cloud, req), ctx);
  if (res === null) {
    throw new Error("not an admin route: " + path);
  }
  return res;
}

async function json(res: Response): Promise<any> {
  return res.json();
}

function count(sql: string, ...args: any[]): number {
  return (db.query(sql).get(...args) as { n: number }).n;
}

function logged(): string {
  return (db.query("select by || ': ' || what w from admin_log order by rowid").all() as Array<{ w: string }>).map((r) => r.w).join("\n");
}

function used(model = "claude-sonnet-5-5", input = 1000, output = 500) {
  return { run: { vendor: "claude-api" as const, model, effort: "medium", speed: "slow" }, use: { ...Price.usage("slow"), input, write: 200, read: 3000, output } };
}

const ADMIN = made("paulo", { admin: true });
const TOKEN = session(ADMIN);

test("Admin.SCHEMA is the table Elumem migrates", () => {
  expect(count("select count(*) n from sqlite_master where name in ('admin_log', 'admin_log_at')")).toBe(2);
});

test("guard: signed out 401, not an admin 403, an admin 200; a demotion acts at once", async () => {
  // end to end: Cloud.http → billing.http (Elumem.ts) → Admin.http
  const out = (await Cloud.http(cloud, request(null, "GET", "/api/admin/me")))!;
  expect(out.status).toBe(401);
  expect(await out.json()).toEqual({ error: "Entre primeiro." });
  const bob = made("bob");
  const bob_token = session(bob);
  const no = (await Cloud.http(cloud, request(bob_token, "GET", "/api/admin/users")))!;
  expect(no.status).toBe(403);
  expect(await no.json()).toEqual({ error: "Só o administrador pode fazer isso." });
  const me = (await Cloud.http(cloud, request(TOKEN, "GET", "/api/admin/me")))!;
  expect(me.status).toBe(200);
  expect(await me.json()).toEqual({ id: ADMIN, login: "paulo", name: "paulo" });
  // every admin route is guarded, mutations included
  for (const [method, path] of [["GET", "/api/admin/settings"], ["POST", "/api/admin/settings"], ["POST", "/api/admin/users/" + bob + "/delete"], ["GET", "/api/admin/usage.csv"]]) {
    expect((await call(null, method, path, method === "POST" ? {} : undefined)).status).toBe(401);
    expect((await call(bob_token, method, path, method === "POST" ? {} : undefined)).status).toBe(403);
  }
  // an admin made, then demoted: their next request is refused
  const cy = made("cy", { admin: true });
  const cy_token = session(cy);
  expect((await call(cy_token, "GET", "/api/admin/me")).status).toBe(200);
  expect((await call(TOKEN, "POST", "/api/admin/users/" + cy, { admin: false })).status).toBe(200);
  expect((await call(cy_token, "GET", "/api/admin/me")).status).toBe(403);
  // a blocked admin too
  Access.update(cloud, cy, { admin: true, blocked: true });
  expect((await call(cy_token, "GET", "/api/admin/me")).status).toBe(403);
  // not ours: passed by
  expect(await Admin.http(cloud, request(TOKEN, "GET", "/api/me"), Cloud.who(cloud, request(TOKEN, "GET", "/api/me")), ctx)).toBeNull();
  // ours, unknown or by the wrong method
  expect((await call(TOKEN, "GET", "/api/admin/nope")).status).toBe(404);
  const wrong = await call(TOKEN, "GET", "/api/admin/users/" + bob + "/code");
  expect(wrong.status).toBe(405);
  expect((await wrong.json()).error).toBe("Use POST.");
});

test("/admin serves the page, no-store, signed in or not", async () => {
  for (const path of ["/admin", "/admin/"]) {
    const res = (await Cloud.http(cloud, request(null, "GET", path)))!;
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toBe("text/html; charset=utf-8");
    expect(res.headers.get("cache-control")).toBe("no-store");
    const html = await res.text();
    expect(html).toContain("<html lang=\"pt-BR\">");
    expect(html).toContain("/api/admin/me");
  }
  expect((await call(null, "POST", "/admin", {})).status).toBe(405);
  expect(await Admin.http(cloud, request(null, "GET", "/admin/x"), null, ctx)).toBeNull();
});

test("mutations take JSON only", async () => {
  const before = count("select count(*) n from users");
  for (const type of ["text/plain", "application/x-www-form-urlencoded", "multipart/form-data; boundary=x"]) {
    const res = await call(TOKEN, "POST", "/api/admin/users", JSON.stringify({ login: "eve" }), type);
    expect(res.status).toBe(415);
    expect((await res.json()).error).toContain("application/json");
  }
  const none = await Admin.http(cloud, new Request(SITE + "/api/admin/users", { method: "POST", headers: { authorization: "Bearer " + TOKEN }, body: "{\"login\":\"eve\"}" }), Cloud.who(cloud, request(TOKEN, "GET", "/")), ctx);
  expect(none!.status).toBe(415);
  expect((await call(TOKEN, "POST", "/api/admin/users", "{not json")).status).toBe(400);
  expect((await call(TOKEN, "POST", "/api/admin/users", "[1]")).status).toBe(400);
  expect(count("select count(*) n from users")).toBe(before);
});

test("a user made gets a code that redeems in the app", async () => {
  const res = await call(TOKEN, "POST", "/api/admin/users", { login: "  Ana@X.com ", name: "Ana", limit_micros: 5_000_000, note: "amiga" });
  expect(res.status).toBe(200);
  const out = await res.json();
  expect(out.user).toMatchObject({ login: "ana@x.com", name: "Ana", admin: false, blocked: false, limit_micros: 5_000_000, effective_limit: 5_000_000, note: "amiga", sessions: 0, fcm_tokens: 0, month_micros: 0, pct: 0, last_seen: null });
  expect(out.user.code_expires).toBe(out.code.expires);
  expect(out.code.code).toMatch(/^[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/);
  expect(out.code.expires).toBeGreaterThan(Date.now() + 6 * 864e5);
  // the app trades it for a session
  const got = (await Cloud.http(cloud, request(null, "POST", "/api/code", { code: out.code.code, device: "Pixel 9" })))!;
  expect(got.status).toBe(200);
  const { token, user } = await got.json();
  expect(user).toEqual({ id: out.user.id, login: "ana@x.com", name: "Ana", admin: false });
  expect(Cloud.who(cloud, request(token, "GET", "/"))).toEqual({ id: out.user.id, name: "ana@x.com" });
  // a duplicate, a bad login
  const dup = await call(TOKEN, "POST", "/api/admin/users", { login: "ana@x.com" });
  expect(dup.status).toBe(409);
  expect(await dup.json()).toEqual({ error: "Esse login já existe." });
  for (const login of ["", "A", "with space", "-x", undefined, 7]) {
    const bad = await call(TOKEN, "POST", "/api/admin/users", { login });
    expect(bad.status).toBe(400);
    expect((await bad.json()).error).toBe("Login inválido: use letras minúsculas, números e . _ @ + -");
  }
  // a fresh code replaces the pending one
  const again = await json(await call(TOKEN, "POST", "/api/admin/users/" + out.user.id + "/code", {}));
  expect(Object.keys(again).sort()).toEqual(["code", "expires"]);
  expect(count("select count(*) n from codes where user = ?", Number(out.user.id))).toBe(1);
  expect((await call(TOKEN, "POST", "/api/admin/users/999999/code", {})).status).toBe(404);
  expect(logged()).toContain("paulo: criou o usuário ana@x.com e gerou um código de acesso");
  expect(logged()).toContain("paulo: gerou um código de acesso para ana@x.com");
  expect(logged()).not.toContain(out.code.code);
  expect(logged()).not.toContain(again.code);
});

test("a block is told to the gate, and /api/app says it", async () => {
  const dan = made("dan");
  const dan_token = session(dan);
  told.length = 0;
  const res = await call(TOKEN, "POST", "/api/admin/users/" + dan, { blocked: true, limit_micros: 2_000_000, name: "Dan", note: "x" });
  expect(res.status).toBe(200);
  expect((await res.json()).user).toMatchObject({ id: dan, blocked: true, limit_micros: 2_000_000, name: "Dan", note: "x" });
  expect(told).toEqual([dan]);
  // the real gate (the billing's own), read again for /api/app
  const app = await (await Cloud.http(cloud, request(dan_token, "GET", "/api/app")))!.json();
  expect(app.quota.blocked).toBe(true);
  expect(logged()).toContain("paulo: bloqueou dan");
  expect(logged()).toContain("paulo: mudou o limite mensal de dan para US$ 2,00");
  // unblocked, the default limit
  await call(TOKEN, "POST", "/api/admin/users/" + dan, { blocked: false, limit_micros: null });
  expect((await (await Cloud.http(cloud, request(dan_token, "GET", "/api/app")))!.json()).quota.blocked).toBe(false);
  expect(logged()).toContain("paulo: mudou o limite mensal de dan para o padrão");
  // bad values, an unknown user, the last admin
  for (const body of [{ limit_micros: -2 }, { limit_micros: 1.5 }, { limit_micros: "5" }, { blocked: "yes" }]) {
    expect((await call(TOKEN, "POST", "/api/admin/users/" + dan, body)).status).toBe(400);
  }
  expect((await call(TOKEN, "POST", "/api/admin/users/999999", { blocked: true })).status).toBe(404);
  for (const body of [{ blocked: true }, { admin: false }]) {
    const last = await call(TOKEN, "POST", "/api/admin/users/" + ADMIN, body);
    expect(last.status).toBe(409);
    expect(await last.json()).toEqual({ error: "Precisa haver pelo menos um administrador ativo." });
  }
  expect(Access.is_admin(cloud, { id: ADMIN, name: "paulo" })).toBe(true);
});

test("a revoke ends sessions and closes their sockets loaded here", async () => {
  const eva = made("eva");
  const a = session(eva);
  const b = session(eva);
  const c = session(eva);
  db.query("insert into fcm_tokens (token, session, user, created, seen) values (?, ?, ?, 0, 0)").run("t".repeat(120), Cloud.hash(a), eva);
  const [sa, sb, sc] = [sock(a), sock(b), sock(c)];
  ctx.chats.set(eva, { socks: new Set<unknown>([sa, sb, sc]) });
  const detail = await json(await call(TOKEN, "GET", "/api/admin/users/" + eva));
  expect(detail.sessions.length).toBe(3);
  const sid = Cloud.hash(a).slice(0, 16);
  expect(detail.sessions.map((s: any) => s.sid)).toContain(sid);
  expect(detail.sessions.find((s: any) => s.sid === sid).fcm).toBe(1);
  // one, by sid
  const one = await call(TOKEN, "POST", "/api/admin/users/" + eva + "/revoke", { sid });
  expect(await one.json()).toEqual({ revoked: 1 });
  expect(sa.closed).toEqual([4003, "sessão encerrada"]);
  expect(sb.closed).toBeNull();
  expect(sc.closed).toBeNull();
  expect(Cloud.who(cloud, request(a, "GET", "/"))).toBeNull();
  expect(Cloud.who(cloud, request(b, "GET", "/"))).not.toBeNull();
  expect(count("select count(*) n from fcm_tokens where user = ?", eva)).toBe(0);
  expect(count("select count(*) n from session_info where hash = ?", Cloud.hash(a))).toBe(0);
  // a bad sid
  expect((await call(TOKEN, "POST", "/api/admin/users/" + eva + "/revoke", { sid: "zz" })).status).toBe(400);
  expect((await call(TOKEN, "POST", "/api/admin/users/" + eva + "/revoke", { sid: 5 })).status).toBe(400);
  // all
  const all = await call(TOKEN, "POST", "/api/admin/users/" + eva + "/revoke", {});
  expect(await all.json()).toEqual({ revoked: 2 });
  expect(sb.closed).toEqual([4003, "sessão encerrada"]);
  expect(sc.closed).toEqual([4003, "sessão encerrada"]);
  expect(count("select count(*) n from sessions where id = ?", eva)).toBe(0);
  expect(count("select count(*) n from session_info where user = ?", eva)).toBe(0);
  expect(logged()).toContain("paulo: encerrou uma sessão de eva (1)");
  expect(logged()).toContain("paulo: encerrou as sessões de eva (2)");
  ctx.chats.delete(eva);
});

test("a delete waits while the chat is loaded, then removes the account and folder; the ledger stays", async () => {
  const fay = made("fay");
  const token = session(fay);
  const s = sock(token);
  const folder = config.DIR + "/users/" + fay;
  fs.mkdirSync(folder, { recursive: true });
  fs.writeFileSync(folder + "/chat.jsonl", "{}\n");
  Usage.record(db, { user: fay, kind: "chat", what: "turn", used: used(), micros: 4321, took: 100 });
  const path = "/api/admin/users/" + fay + "/delete";
  // the login typed wrong, oneself
  expect((await call(TOKEN, "POST", path, { confirm: "FAY" })).status).toBe(400);
  expect((await call(TOKEN, "POST", path, {})).status).toBe(400);
  const self = await call(TOKEN, "POST", "/api/admin/users/" + ADMIN + "/delete", { confirm: "paulo" });
  expect(self.status).toBe(400);
  // loaded here: sessions ended, sockets closed, 409
  ctx.chats.set(fay, { socks: new Set<unknown>([s]) });
  const held = await call(TOKEN, "POST", path, { confirm: "fay" });
  expect(held.status).toBe(409);
  expect(await held.json()).toEqual({ error: "O chat ainda está aberto; tente de novo em alguns segundos." });
  expect(s.closed).toEqual([4003, "sessão encerrada"]);
  expect(count("select count(*) n from sessions where id = ?", fay)).toBe(0);
  expect(count("select count(*) n from users where id = ?", Number(fay))).toBe(1);
  expect(fs.existsSync(folder)).toBe(true);
  // let go: done
  ctx.chats.delete(fay);
  const done = await call(TOKEN, "POST", path, { confirm: "fay" });
  expect(done.status).toBe(200);
  expect(await done.json()).toEqual({ ok: true });
  expect(count("select count(*) n from users where id = ?", Number(fay))).toBe(0);
  expect(count("select count(*) n from members where user = ?", Number(fay))).toBe(0);
  expect(count("select count(*) n from codes where user = ?", Number(fay))).toBe(0);
  expect(fs.existsSync(folder)).toBe(false);
  expect(count("select count(*) n from usage where user = ?", fay)).toBe(1);
  expect((await call(TOKEN, "GET", "/api/admin/users/" + fay)).status).toBe(404);
  const o = await json(await call(TOKEN, "GET", "/api/admin/overview"));
  expect(o.top_users).toContainEqual({ id: fay, name: "(apagado)", micros: 4321 });
  expect(logged()).toContain("paulo: apagou o usuário fay, com o chat e a memória");
});

test("a user's id in the path is canonical: a padded or unsafe one is no route", async () => {
  const pad = made("pad");
  const token = session(pad);
  const s = sock(token);
  ctx.chats.set(pad, { socks: new Set<unknown>([s]) });
  told.length = 0;
  // padded: the db would find pad, the chats, the gate and sessions not
  for (const id of ["0" + pad, "00" + pad, "0", "1234567890123456"]) {
    for (const [method, tail, body] of [["GET", "", undefined], ["POST", "", { blocked: true }], ["POST", "/code", {}], ["POST", "/revoke", {}], ["POST", "/delete", { confirm: "pad" }]] as const) {
      expect((await call(TOKEN, method, "/api/admin/users/" + id + tail, body)).status).toBe(404);
    }
  }
  expect(s.closed).toBeNull();
  expect(told).toEqual([]);
  expect(count("select count(*) n from users where id = ?", Number(pad))).toBe(1);
  expect(count("select count(*) n from sessions where id = ?", pad)).toBe(1);
  expect(Access.member(cloud, pad)!.blocked).toBe(false);
  // the canonical one: the chat's guard holds, its socket closed
  const held = await call(TOKEN, "POST", "/api/admin/users/" + pad + "/delete", { confirm: "pad" });
  expect(held.status).toBe(409);
  expect(s.closed).toEqual([4003, "sessão encerrada"]);
  ctx.chats.delete(pad);
});

test("settings: never a secret out, errors passed on, the log by hint", async () => {
  const SECRET = "sk-ant-api03-THE-RAW-SECRET-0123456789wxyz";
  const OR = "sk-or-v1-ANOTHER-RAW-SECRET-abcdef9876";
  told.length = 0;
  const res = await call(TOKEN, "POST", "/api/admin/settings", { changes: { "key.anthropic": SECRET, "key.openrouter": OR, "provider.mode": "openrouter", "limit.default_micros": "3000000" } });
  expect(res.status).toBe(200);
  const text = await res.text();
  expect(text).not.toContain(SECRET);
  expect(text).not.toContain(OR);
  const out = JSON.parse(text).settings;
  expect(out.mode).toBe("openrouter");
  expect(out.keys.anthropic).toMatchObject({ set: true, source: "painel" });
  expect(out.keys.anthropic.hint.endsWith("wxyz")).toBe(true);
  expect(out.limit).toBe(3_000_000);
  expect(told).toEqual(["*"]);
  // the GET and the overview neither
  for (const path of ["/api/admin/settings", "/api/admin/overview"]) {
    const body = await (await call(TOKEN, "GET", path)).text();
    expect(body).not.toContain(SECRET);
    expect(body).not.toContain(OR);
  }
  expect((await json(await call(TOKEN, "GET", "/api/admin/users"))).default_limit_micros).toBe(3_000_000);
  // validation errors pass, and nothing is written
  const cases: Array<[object, string]> = [
    [{ "provider.mode": "both" }, "Modo inválido: use anthropic ou openrouter."],
    [{ "key.openai": "has space" }, "Chave inválida: não pode ter espaços."],
    [{ "nope.key": "1" }, "Configuração desconhecida: nope.key."],
  ];
  for (const [changes, error] of cases) {
    const bad = await call(TOKEN, "POST", "/api/admin/settings", { changes });
    expect(bad.status).toBe(400);
    expect(await bad.json()).toEqual({ error });
  }
  expect((await call(TOKEN, "POST", "/api/admin/settings", { changes: "x" })).status).toBe(400);
  expect((await call(TOKEN, "POST", "/api/admin/settings", {})).status).toBe(400);
  expect((await json(await call(TOKEN, "GET", "/api/admin/settings"))).mode).toBe("openrouter");
  // removed: back to the environment (none here)
  await call(TOKEN, "POST", "/api/admin/settings", { changes: { "key.openrouter": null, "provider.mode": "anthropic", "limit.default_micros": null } });
  const after = await json(await call(TOKEN, "GET", "/api/admin/settings"));
  expect(after.keys.openrouter).toEqual({ set: false, source: "none", hint: "" });
  // the log: hints, never the keys
  const log = logged();
  expect(log).not.toContain(SECRET);
  expect(log).not.toContain(OR);
  expect(log).toContain("paulo: trocou a chave Anthropic (sk-ant-…wxyz)");
  expect(log).toContain("paulo: mudou o modo para OpenRouter");
  expect(log).toContain("paulo: mudou o limite mensal padrão para US$ 3,00");
  expect(log).toContain("paulo: removeu a chave OpenRouter do painel");
  const page = await json(await call(TOKEN, "GET", "/api/admin/log?limit=2"));
  expect(page.log.length).toBe(2);
  expect(page.log[0].at).toBeGreaterThanOrEqual(page.log[1].at);
  expect(Object.keys(page.log[0]).sort()).toEqual(["at", "by", "what"]);
});

test("overview, users, a user's detail and the CSV", async () => {
  const gil = made("gil", { limit_micros: 1_000_000 });
  const now = Date.now();
  Usage.record(db, { user: gil, kind: "chat", what: "turn", used: used("claude-sonnet-5-5"), micros: 250_000, took: 1200, at: now });
  Usage.record(db, { user: gil, kind: "compactor", what: "sum", used: used("claude-haiku-5-5"), micros: 50_000, took: 800, at: now });
  const o = await json(await call(TOKEN, "GET", "/api/admin/overview?days=3"));
  expect(o.month).toBe(brt_month(now));
  expect(o.series.length).toBe(7);
  expect(o.series.at(-1).day).toBe(brt_day(now));
  expect(Object.keys(o.totals).sort()).toEqual(["month", "today", "week"]);
  expect(Object.keys(o.totals.month).sort()).toEqual(["cache_read", "cache_write", "input", "micros", "output", "provider_micros", "requests", "searches", "seconds", "users"]);
  expect(o.totals.today.micros).toBeGreaterThanOrEqual(300_000);
  expect(o.by_model.map((r: any) => r.model)).toContain("claude-haiku-5-5");
  expect(o.by_kind.map((r: any) => r.kind)).toContain("compactor");
  expect(o.top_users[0]).toEqual({ id: gil, name: "gil", micros: 300_000 });
  expect(o.cache_ratio).toBeGreaterThan(0);
  expect(o.provider).toMatchObject({ mode: "anthropic", pin: true });
  expect(o.provider.keys.anthropic.set).toBe(true);
  expect(o.fx_brl).toBeNull();
  // the backup to outside the machine: none yet, then as its script left it
  expect(o.backup).toBeNull();
  fs.mkdirSync(config.DIR + "/backup", { recursive: true });
  fs.writeFileSync(config.DIR + "/backup/last.json", '{"at":1796621181000,"ok":false,"step":"envio"}\n');
  expect((await json(await call(TOKEN, "GET", "/api/admin/overview"))).backup).toEqual({ at: 1796621181000, ok: false, step: "envio" });
  fs.writeFileSync(config.DIR + "/backup/last.json", "{half");
  expect((await json(await call(TOKEN, "GET", "/api/admin/overview"))).backup).toBeNull();
  expect((await json(await call(TOKEN, "GET", "/api/admin/overview"))).series.length).toBe(30);
  expect((await json(await call(TOKEN, "GET", "/api/admin/overview?days=900"))).series.length).toBe(90);
  // the list
  const list = await json(await call(TOKEN, "GET", "/api/admin/users"));
  expect(list.default_limit_micros).toBe(-1);
  const row = list.users.find((u: any) => u.id === gil);
  expect(Object.keys(row).sort()).toEqual(["admin", "blocked", "code_expires", "created", "effective_limit", "fcm_tokens", "id", "last_seen", "limit_micros", "login", "month_micros", "month_requests", "name", "note", "pct", "sessions", "today_micros", "week_micros"].sort());
  expect(row).toMatchObject({ login: "gil", effective_limit: 1_000_000, month_micros: 300_000, month_requests: 2, today_micros: 300_000, week_micros: 300_000, pct: 30, sessions: 0 });
  expect(row.last_seen).toBeGreaterThanOrEqual(now);
  expect(list.users.find((u: any) => u.id === ADMIN)).toMatchObject({ effective_limit: -1, pct: null, admin: true, sessions: 1 });
  // the detail
  const d = await json(await call(TOKEN, "GET", "/api/admin/users/" + gil));
  expect(d.user.id).toBe(gil);
  expect(Object.keys(d.usage).sort()).toEqual(["month", "prev_month", "today", "week"]);
  expect(d.usage.month.micros).toBe(300_000);
  expect(d.usage.prev_month.micros).toBe(0);
  expect(d.series.length).toBe(30);
  expect(d.by_kind.length).toBe(2);
  expect(d.by_model.length).toBe(2);
  expect(d.sessions).toEqual([]);
  expect(d.code).toBeNull();
  const c = await json(await call(TOKEN, "POST", "/api/admin/users/" + gil + "/code", {}));
  expect((await json(await call(TOKEN, "GET", "/api/admin/users/" + gil))).code).toEqual({ expires: c.expires });
  // the CSV of the month
  const csv = await call(TOKEN, "GET", "/api/admin/usage.csv?month=" + brt_month(now));
  expect(csv.status).toBe(200);
  expect(csv.headers.get("content-type")).toBe("text/csv; charset=utf-8");
  expect(csv.headers.get("content-disposition")).toBe("attachment; filename=\"elumem-uso-" + brt_month(now) + ".csv\"");
  const lines = (await csv.text()).trim().split("\r\n");
  expect(lines[0].startsWith("id,at,day,user,login,")).toBe(true);
  expect(lines.filter((l) => l.includes(",gil,")).length).toBe(2);
  expect((await call(TOKEN, "GET", "/api/admin/usage.csv?month=2026-13")).status).toBe(400);
});

test("a user's brief: written by the admin alone, whole, capped, shown to the model under its head", async () => {
  const ana = made("ana-brief");
  const hers = session(ana);
  const path = "/api/admin/users/" + ana + "/brief";
  expect((await json(await call(TOKEN, "GET", "/api/admin/users/" + ana))).brief).toBe("");
  expect(Brief.show("")).toBe("");
  // only the admin, only a text
  expect((await call(hers, "POST", path, { text: "sou admin" })).status).toBe(403);
  expect((await call(null, "POST", path, { text: "x" })).status).toBe(401);
  expect((await call(TOKEN, "POST", path, {})).status).toBe(400);
  expect((await call(TOKEN, "POST", "/api/admin/users/999999/brief", { text: "x" })).status).toBe(404);
  expect(Brief.load(Brief.dir(ana))).toBe("");
  // written whole, its ends trimmed, its line ends one kind
  expect(await json(await call(TOKEN, "POST", path, { text: "  Dona da rede Croc.\r\nQuatro lojas.\n\n" }))).toEqual({ brief: "Dona da rede Croc.\nQuatro lojas." });
  expect(fs.readFileSync(config.DIR + "/users/" + ana + "/brief.txt", "utf8")).toBe("Dona da rede Croc.\nQuatro lojas.");
  const got = await json(await call(TOKEN, "GET", "/api/admin/users/" + ana));
  expect(got.brief).toBe("Dona da rede Croc.\nQuatro lojas.");
  expect(got.brief_max).toBe(6000);
  expect(Brief.show(got.brief)).toMatch(/^From the admin who runs this Elumem, about this user \([^)]+\):\n\nDona da rede Croc\.\nQuatro lojas\.$/);
  expect(logged()).toContain("paulo: escreveu o que o Elumem sabe de ana-brief pelo admin (32 bytes)");
  // over its bytes (not its characters): refused, the one there kept
  const big = await call(TOKEN, "POST", path, { text: "ç".repeat(3001) });
  expect(big.status).toBe(400);
  expect((await json(big)).error).toContain("6002");
  expect(Brief.load(Brief.dir(ana))).toBe("Dona da rede Croc.\nQuatro lojas.");
  expect((await call(TOKEN, "POST", path, { text: "ç".repeat(3000) })).status).toBe(200);
  // another user's is their own
  expect((await json(await call(TOKEN, "GET", "/api/admin/users/" + ADMIN))).brief).toBe("");
  // empty: it goes
  expect(await json(await call(TOKEN, "POST", path, { text: "  \n" }))).toEqual({ brief: "" });
  expect(fs.existsSync(config.DIR + "/users/" + ana + "/brief.txt")).toBe(false);
  expect(logged()).toContain("paulo: apagou o que o Elumem sabe de ana-brief pelo admin");
});

test("provider test and credit go through Provider", async () => {
  const seen: Array<{ url: string; init: any }> = [];
  const keep = Provider.fetch;
  Provider.fetch = (async (url: any, init: any) => {
    seen.push({ url: String(url), init });
    if (String(url).endsWith("/key")) {
      return Response.json({ data: { limit: 10, limit_remaining: 7.5, usage: 2.5, usage_daily: 0.1, usage_monthly: 2, limit_reset: "monthly" } });
    }
    return Response.json({ content: [{ type: "text", text: "ok" }] });
  }) as any;
  try {
    const r = await json(await call(TOKEN, "POST", "/api/admin/provider/test", { mode: "anthropic" }));
    expect(r).toMatchObject({ ok: true, mode: "anthropic", model: "claude-haiku-5-5", reply: "ok" });
    expect(seen[0].url).toBe("https://api.anthropic.com/v1/messages");
    expect((await call(TOKEN, "POST", "/api/admin/provider/test", { mode: "gpt" })).status).toBe(400);
    // no OpenRouter key: an error, no request
    const n = seen.length;
    const none = await json(await call(TOKEN, "POST", "/api/admin/provider/test", { mode: "openrouter" }));
    expect(none.ok).toBe(false);
    expect(seen.length).toBe(n);
    expect(await json(await call(TOKEN, "GET", "/api/admin/openrouter/credit"))).toEqual({ error: "Falta a chave OpenRouter." });
    await call(TOKEN, "POST", "/api/admin/settings", { changes: { "key.openrouter": "sk-or-v1-0123456789abcdef" } });
    expect(await json(await call(TOKEN, "GET", "/api/admin/openrouter/credit"))).toEqual({ limit: 10, remaining: 7.5, usage: 2.5, usage_daily: 0.1, usage_monthly: 2, reset: "monthly" });
    expect(logged()).not.toContain("sk-or-v1-0123456789abcdef");
  } finally {
    Provider.fetch = keep;
  }
});

test("push: files checked together, then a test to a user's phones", async () => {
  const { privateKey } = crypto.generateKeyPairSync("rsa", { modulusLength: 2048, privateKeyEncoding: { type: "pkcs8", format: "pem" }, publicKeyEncoding: { type: "spki", format: "pem" } });
  const account = (project: string) => JSON.stringify({ type: "service_account", project_id: project, private_key_id: "kid0123456789abcdef", private_key: privateKey, client_email: "push@" + project + ".iam.gserviceaccount.com", token_uri: "https://oauth2.googleapis.com/token" });
  const services = (project: string) => JSON.stringify({ project_info: { project_id: project, project_number: "123", storage_bucket: project + ".appspot.com" }, client: [{ client_info: { mobilesdk_app_id: "1:123:android:abc", android_client_info: { package_name: "com.paulo.elumem" } }, api_key: [{ current_key: "AIza-test" }] }] });
  const bad = await call(TOKEN, "POST", "/api/admin/push", { service_account: account("proj-a"), google_services: services("proj-b") });
  expect(bad.status).toBe(400);
  expect(await bad.json()).toEqual({ error: "Os dois arquivos são de projetos Firebase diferentes (proj-a ≠ proj-b)." });
  expect((await json(await call(TOKEN, "GET", "/api/admin/settings"))).fcm.service_account.set).toBe(false);
  expect((await call(TOKEN, "POST", "/api/admin/push", { service_account: 5 })).status).toBe(400);
  // one at a time, as the page sends them
  const one = await json(await call(TOKEN, "POST", "/api/admin/push", { service_account: account("proj-a") }));
  expect(one.push.configured).toBe(false);
  const two = await json(await call(TOKEN, "POST", "/api/admin/push", { google_services: services("proj-a"), style: "data" }));
  expect(two.push).toMatchObject({ configured: true, project: "proj-a", client_email: "push@proj-a.iam.gserviceaccount.com", package: "com.paulo.elumem", style: "data", problems: [] });
  // a package google-services.json has no app for
  expect((await call(TOKEN, "POST", "/api/admin/push", { package: "com.other.app" })).status).toBe(400);
  const settings = await (await call(TOKEN, "GET", "/api/admin/settings")).text();
  expect(settings).not.toContain("PRIVATE KEY");
  expect(logged()).not.toContain("PRIVATE KEY");
  expect(logged()).toContain("paulo: enviou a conta de serviço do Firebase (push@proj-a.iam.gserviceaccount.com)");
  expect(logged()).toContain("paulo: enviou o google-services.json (projeto proj-a)");
  // the test: to every phone of the user's
  const hal = made("hal");
  const token = session(hal);
  const fcm = "f".repeat(140);
  db.query("insert into fcm_tokens (token, session, user, created, seen) values (?, ?, ?, 0, 0)").run(fcm, Cloud.hash(token), hal);
  const sent: any[] = [];
  const keep = Push.fetch;
  Push.forget();
  Push.fetch = (async (url: any, init: any) => {
    if (String(url).startsWith("https://oauth2.googleapis.com/")) {
      return Response.json({ access_token: "ya29.test", expires_in: 3600 });
    }
    sent.push({ url: String(url), body: JSON.parse(init.body) });
    return Response.json({ name: "projects/proj-a/messages/1" });
  }) as any;
  try {
    const out = await json(await call(TOKEN, "POST", "/api/admin/push/test", { user: hal }));
    expect(out.results).toEqual([{ token: "…" + fcm.slice(-8), ok: true, status: 200 }]);
    expect(sent.length).toBe(1);
    expect(sent[0].url).toBe("https://fcm.googleapis.com/v1/projects/proj-a/messages:send");
    expect(sent[0].body.message.data.body).toBe("Teste de notificação do Elumem");
    expect(sent[0].body.message.data.title).toBe("Elumem");
    expect((await call(TOKEN, "POST", "/api/admin/push/test", { user: "999999" })).status).toBe(404);
    expect(await json(await call(TOKEN, "POST", "/api/admin/push/test", { user: ADMIN }))).toEqual({ results: [] });
  } finally {
    Push.fetch = keep;
  }
});
