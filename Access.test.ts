// Access test
// ===========
// `bun test --isolate Access.test.ts`. On one cloud.db opened as the
// server opens it (Cloud.open, so Elumem's billing and tables): sign-up
// is closed (a link or a terminal for an unknown or blocked address
// makes no account and no session; a known one signs in); a code's
// format, its lenient reading, single use, expiry, a new one killing the
// old, a blocked member's spent and refused; misses capped by network
// and in all (which never locks out a network that hasn't missed),
// lifted as time passes; /api/code JSON only and bounded however sent;
// /api/code's token (Bearer) and its
// cookie (web), the device kept; a session's last_seen written at most
// every 5 minutes; /api/app signed out and in; a revoke by sid and of
// all, its triggers; the admin's bootstrap; the last admin kept.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-access-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Usage, BLOCKED } = await import("./Usage.ts");
const { Settings } = await import("./Settings.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);
const db = cloud.db;

afterAll(() => {
  db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

const SITE = "http://127.0.0.1";
const CODE = /^[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/;

// a member made by the admin, and its id
function made(login: string, x: { admin?: boolean; limit_micros?: number | null } = {}): string {
  const m = Access.create(cloud, { login, ...x });
  if ("error" in m) {
    throw new Error(m.error);
  }
  return m.id;
}

function count(sql: string, ...args: any[]): number {
  return (db.query(sql).get(...args) as { n: number }).n;
}

function post(path: string, body: unknown, headers: Record<string, string> = {}): Request {
  return new Request(SITE + path, { method: "POST", headers: { "content-type": "application/json", ...headers }, body: JSON.stringify(body) });
}

// a request as the server takes it: Cloud.http with its user
async function http(req: Request): Promise<Response | null> {
  return Cloud.http(cloud, req);
}

function fresh_fails(): void {
  db.query("delete from code_fails").run();
}

test("sign-up is closed: links and terminals find accounts, never make one", async () => {
  const users = () => count("select count(*) n from users");
  const before = users();
  // an emailed link for an unknown address: expired, no account, no session
  const t = Cloud.ticket(cloud, { who: "stranger@x.com", session: null }, 60000);
  const res = (await http(new Request(SITE + "/auth?t=" + t)))!;
  expect(res.status).toBe(302);
  expect(res.headers.get("location")).toBe(SITE + "/?expired=1");
  expect(res.headers.get("set-cookie")).toBeNull();
  expect(users()).toBe(before);
  // a terminal's, the right code typed: still none
  const session = Cloud.hash(Cloud.random());
  const tt = Cloud.ticket(cloud, { who: "term@x.com", session }, 60000);
  const form = new URLSearchParams({ t: tt, code: Cloud.code(session) }).toString();
  const confirmed = await Cloud.confirm(cloud, new Request(SITE + "/auth", { method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" }, body: form }));
  expect(confirmed.headers.get("location")).toBe(SITE + "/?expired=1");
  expect(db.query("select 1 from sessions where hash = ?").get(session)).toBeNull();
  expect(users()).toBe(before);
  // a known one signs in
  const id = made("known@x.com");
  const k = Cloud.ticket(cloud, { who: "known@x.com", session: null }, 60000);
  const ok = (await http(new Request(SITE + "/auth?t=" + k)))!;
  expect(ok.headers.get("set-cookie")).toMatch(/^unii=[\w-]{43};/);
  expect(Access.account(cloud, "known@x.com")).toEqual({ id, name: "known@x.com" });
  // blocked: refused
  expect("error" in Access.update(cloud, id, { blocked: true })).toBe(false);
  const b = Cloud.ticket(cloud, { who: "known@x.com", session: null }, 60000);
  expect((await http(new Request(SITE + "/auth?t=" + b)))!.headers.get("location")).toBe(SITE + "/?expired=1");
  expect(Access.account(cloud, "known@x.com")).toBeNull();
  expect(Access.account(cloud, "nobody@x.com")).toBeNull();
});

test("logins: normalised, checked, unique", () => {
  expect(Access.normalize_login("  Ana@X.com ")).toBe("ana@x.com");
  expect(Access.normalize_login("a")).toBeNull();
  expect(Access.normalize_login("-ana")).toBeNull();
  expect(Access.normalize_login("ana maria")).toBeNull();
  expect(Access.normalize_login("x".repeat(65))).toBeNull();
  expect(Access.create(cloud, { login: "bad login" })).toEqual({ error: "Login inválido: use letras minúsculas, números e . _ @ + -", status: 400 });
  const id = made("Ana", { limit_micros: 5_000_000 });
  expect(Access.create(cloud, { login: "ANA" })).toEqual({ error: "Esse login já existe.", status: 409 });
  expect(Access.create(cloud, { login: "zed", limit_micros: -2 })).toMatchObject({ status: 400 });
  expect(Access.create(cloud, { login: "zed", limit_micros: 1.5 })).toMatchObject({ status: 400 });
  const m = Access.member(cloud, id)!;
  expect(m).toMatchObject({ id, login: "ana", name: "", admin: false, blocked: false, limit_micros: 5_000_000, note: "" });
  expect(Access.display(m)).toBe("ana");
  expect(Access.display(Access.update(cloud, id, { name: " Ana Maria ", note: "amiga" }) as any)).toBe("Ana Maria");
  expect(Access.update(cloud, id, { limit_micros: null })).toMatchObject({ limit_micros: null, name: "Ana Maria", note: "amiga" });
  expect(Access.update(cloud, id, { admin: "yes" as any })).toMatchObject({ status: 400 });
  expect(Access.update(cloud, "999999", { name: "x" })).toEqual({ error: "Usuário não encontrado.", status: 404 });
  expect(Access.member(cloud, "u1")).toBeNull();
  expect(Access.members(cloud).map((x) => x.login)).toContain("ana");
});

test("codes: format, lenient reading, single use, expiry, a new one kills the old", () => {
  fresh_fails();
  const id = made("codes@x.com");
  const { code, expires } = Access.issue(cloud, id, "test");
  expect(code).toMatch(CODE);
  expect(expires - Date.now()).toBeGreaterThan(Access.CODE_TTL - 5000);
  expect(Access.pending(cloud, id)).toEqual({ expires });
  // stored only as a hash
  expect(JSON.stringify(db.query("select * from codes").all())).not.toContain(code.replace("-", ""));

  expect(Access.normalize_code("ab-cd ef.gh")).toBe("ABCDEFGH");
  expect(Access.normalize_code("o0Il-L1oo")).toBe("00111100");
  expect(Access.normalize_code("ABCU-EFGH")).toBeNull();
  expect(Access.normalize_code("ABC-EFGH")).toBeNull();
  expect(Access.normalize_code("ABCDE-FGHJ")).toBeNull();

  // typed lowercase, no dash, 0 as o and 1 as l
  const typed = code.replace("-", "").toLowerCase().replace(/0/g, "o").replace(/1/g, "l");
  const got = Access.redeem(cloud, typed, "Pixel 9 · Android 16", "1.1.1.1");
  expect("token" in got).toBe(true);
  expect(Access.pending(cloud, id)).toBeNull();
  expect(Access.redeem(cloud, code, "", "1.1.1.1")).toEqual({ error: "Código inválido ou expirado.", status: 400 });

  // expired
  const late = Access.issue(cloud, id, "test");
  db.query("update codes set expires = ?").run(Date.now() - 1);
  expect(Access.redeem(cloud, late.code, "", "1.1.1.2")).toMatchObject({ status: 400 });

  // a new code kills the old
  const old = Access.issue(cloud, id, "test");
  const now = Access.issue(cloud, id, "test");
  expect(count("select count(*) n from codes where user = ?", Number(id))).toBe(1);
  expect(Access.redeem(cloud, old.code, "", "1.1.1.3")).toMatchObject({ status: 400 });
  expect("token" in Access.redeem(cloud, now.code, "", "1.1.1.3")).toBe(true);
  expect(() => Access.issue(cloud, "999999", "test")).toThrow("Usuário não encontrado.");
});

test("a blocked member's code is spent and refused (403)", () => {
  fresh_fails();
  const id = made("blocked@x.com");
  const { code } = Access.issue(cloud, id, "test");
  Access.update(cloud, id, { blocked: true });
  const sessions = count("select count(*) n from sessions");
  expect(Access.redeem(cloud, code, "", "2.2.2.2")).toEqual({ error: BLOCKED, status: 403 });
  expect(count("select count(*) n from sessions")).toBe(sessions);
  Access.update(cloud, id, { blocked: false });
  expect(Access.redeem(cloud, code, "", "2.2.2.2")).toMatchObject({ status: 400 });
});

test("misses: 5 a network in 15 minutes, 50 in all an hour; time lifts them", () => {
  fresh_fails();
  const id = made("rate@x.com");
  for (let k = 0; k < 5; k++) {
    expect(Access.redeem(cloud, "ZZZZ-ZZZZ", "", "6.6.6.6")).toMatchObject({ status: 400 });
  }
  const { code } = Access.issue(cloud, id, "test");
  // capped before the code is looked at: even a right one, and it stays good
  expect(Access.redeem(cloud, code, "", "6.6.6.6")).toEqual({ error: "Muitas tentativas. Tente de novo em 15 minutos.", status: 429 });
  expect(Access.redeem(cloud, "bad", "", "7.7.7.7")).toMatchObject({ status: 400 });
  db.query("update code_fails set at = at - ? where net = ?").run(16 * 60e3, "6.6.6.6");
  expect("token" in Access.redeem(cloud, code, "", "6.6.6.6")).toBe(true);

  // everyone's: past 50 an hour, a network that missed in it is refused
  fresh_fails();
  for (let k = 0; k < 50; k++) {
    db.query("insert into code_fails values (?, ?)").run("10.0.0." + k, Date.now() - 1000);
  }
  expect(Access.redeem(cloud, "ZZZZ-ZZZZ", "", "10.0.0.1")).toMatchObject({ status: 429 });
  // one with none gets its try: a miss, then refused
  expect(Access.redeem(cloud, "ZZZZ-ZZZZ", "", "8.8.8.8")).toMatchObject({ status: 400 });
  expect(Access.redeem(cloud, "ZZZZ-ZZZZ", "", "8.8.8.8")).toMatchObject({ status: 429 });
  db.query("update code_fails set at = at - ?").run(61 * 60e3);
  expect(Access.redeem(cloud, "ZZZZ-ZZZZ", "", "8.8.8.8")).toMatchObject({ status: 400 });
  // a day on, misses go as the next redeem passes
  db.query("update code_fails set at = at - ?").run(864e5 + 1000);
  Access.redeem(cloud, "ZZZZ-ZZZZ", "", "8.8.8.9");
  expect(count("select count(*) n from code_fails")).toBe(1);
  fresh_fails();
});

test("a few networks' misses can't lock a right code out (everyone's cap)", () => {
  fresh_fails();
  const id = made("victim@x.com");
  const { code } = Access.issue(cloud, id, "test");
  // 10 networks, 5 misses each (any garbage counts): 50 in the hour
  for (let n = 0; n < 10; n++) {
    for (let k = 0; k < 5; k++) {
      Access.redeem(cloud, "xx", "", "6.6.6." + n);
    }
  }
  expect(count("select count(*) n from code_fails")).toBe(50);
  // the attackers' networks are refused, even a right code, which stays good
  expect(Access.redeem(cloud, code, "", "6.6.6.0")).toMatchObject({ status: 429 });
  // the admin or a friend on a network of their own comes in
  const got = Access.redeem(cloud, code, "phone", "1.2.3.4");
  expect("token" in got).toBe(true);
  fresh_fails();
});

test("/api/code: JSON only, 4 KB at most, however sent", async () => {
  fresh_fails();
  const id = made("body@x.com");
  const { code } = Access.issue(cloud, id, "test");
  // a form's text/plain (a login CSRF): refused unread, the code still good
  const form = new Request(SITE + "/api/code", { method: "POST", headers: { "content-type": "text/plain" }, body: JSON.stringify({ code, web: true }) });
  const plain = (await http(form))!;
  expect(plain.status).toBe(415);
  expect(plain.headers.get("set-cookie")).toBeNull();
  // too big, by its length or by a stream with none
  const said = (await http(post("/api/code", { code, device: "x".repeat(5000) })))!;
  expect(said.status).toBe(413);
  const chunk = new TextEncoder().encode(" ".repeat(1024));
  let sent = 0;
  const stream = new ReadableStream<Uint8Array>({
    pull(c) {
      sent += 1;
      sent > 64 ? c.close() : c.enqueue(chunk);
    },
  });
  const streamed = new Request(SITE + "/api/code", { method: "POST", headers: { "content-type": "application/json" }, body: stream, duplex: "half" } as RequestInit);
  expect((await http(streamed))!.status).toBe(413);
  expect(sent).toBeLessThan(64);
  expect(count("select count(*) n from code_fails")).toBe(0);
  // bad JSON or not an object: a miss like any other
  const junk = new Request(SITE + "/api/code", { method: "POST", headers: { "content-type": "application/json" }, body: "[1," });
  expect((await http(junk))!.status).toBe(400);
  expect((await http(post("/api/code", [code])))!.status).toBe(400);
  expect((await http(post("/api/code", { code })))!.status).toBe(200);
  fresh_fails();
});

test("/api/code: a Bearer token, the device kept, a cookie for the web", async () => {
  fresh_fails();
  const id = made("phone@x.com");
  Access.update(cloud, id, { name: "Fone" });
  const { code } = Access.issue(cloud, id, "test");
  const res = (await http(post("/api/code", { code, device: "Pixel 9 · Android 16" }, { "x-forwarded-for": "9.9.9.9" })))!;
  expect(res.status).toBe(200);
  expect(res.headers.get("set-cookie")).toBeNull();
  const out = await res.json();
  expect(out.token).toMatch(/^[\w-]{43}$/);
  expect(out.user).toEqual({ id, login: "phone@x.com", name: "Fone", admin: false });
  const bearer = new Request(SITE + "/api/me", { headers: { authorization: "Bearer " + out.token } });
  expect(Cloud.who(cloud, bearer)).toEqual({ id, name: "phone@x.com" });
  const info = db.query("select user, device, created, last_seen from session_info where hash = ?").get(Cloud.hash(out.token)) as any;
  expect(info).toMatchObject({ user: id, device: "Pixel 9 · Android 16" });
  expect(info.created).toBe(info.last_seen);

  // the web: the cookie, as Cloud's sign-in sets it; a long or empty device
  const again = Access.issue(cloud, id, "test");
  const web = (await http(post("/api/code", { code: again.code, device: "x".repeat(300), web: true })))!;
  const token = (await web.json()).token;
  expect(web.headers.get("set-cookie")).toBe("unii=" + token + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=31536000");
  expect((db.query("select device from session_info where hash = ?").get(Cloud.hash(token)) as any).device).toBe("x".repeat(100));
  const third = Access.issue(cloud, id, "test");
  const plain = await (await http(post("/api/code", { code: third.code })))!.json();
  expect((db.query("select device from session_info where hash = ?").get(Cloud.hash(plain.token)) as any).device).toBe("Dispositivo");

  // a bad one, counted against the forwarded network
  const bad = (await http(post("/api/code", { code: "nope" }, { "x-forwarded-for": "9.9.9.9, 10.0.0.1" })))!;
  expect(bad.status).toBe(400);
  expect(await bad.json()).toEqual({ error: "Código inválido ou expirado." });
  expect(count("select count(*) n from code_fails where net = ?", "9.9.9.9")).toBe(1);
  expect((await http(new Request(SITE + "/api/code")))!.status).toBe(405);
  fresh_fails();
});

test("last_seen: written at most every 5 minutes; a session made by no code gets its row", () => {
  const id = made("seen@x.com");
  const token = Cloud.session(cloud, { id, name: "seen@x.com" });
  const hash = Cloud.hash(token);
  const row = () => db.query("select device, created, last_seen from session_info where hash = ?").get(hash) as any;
  const t0 = Date.now() + 1e9;
  Access.seen(cloud, hash, t0);
  expect(row()).toEqual({ device: "", created: t0, last_seen: t0 });
  Access.seen(cloud, hash, t0 + 60e3);
  expect(row().last_seen).toBe(t0);
  Access.seen(cloud, hash, t0 + 5 * 60e3);
  expect(row()).toEqual({ device: "", created: t0, last_seen: t0 + 5 * 60e3 });
  // a hash with no session: no row
  Access.seen(cloud, "f".repeat(64), t0);
  expect(db.query("select 1 from session_info where hash = ?").get("f".repeat(64))).toBeNull();
});

test("/api/app: signed out, signed in with the quota (no money)", async () => {
  const out = await (await http(new Request(SITE + "/api/app")))!.json();
  expect(out).toEqual({ name: "Elumem", signup: "code", voice: expect.stringMatching(/^(server|device)$/), push: false });
  Settings.set({ "voice.transcriber": "off" }, "test");
  expect((await (await http(new Request(SITE + "/api/app")))!.json()).voice).toBe("device");
  Settings.set({ "voice.transcriber": "openai:gpt-transcribe" }, "test");
  expect((await (await http(new Request(SITE + "/api/app")))!.json()).voice).toBe("server");

  const id = made("app@x.com", { limit_micros: 1_000_000 });
  Access.update(cloud, id, { name: "Apa" });
  const token = Cloud.session(cloud, { id, name: "app@x.com" });
  const auth = { authorization: "Bearer " + token };
  Usage.record(db, { user: id, kind: "chat", what: "turn", micros: 420_000, took: 1, used: { run: { vendor: "claude-api", model: "claude-haiku-5-5", effort: "low", speed: "slow" }, use: { input: 1, write: 0, read: 0, output: 1, searches: 0, seconds: 0, speed: "slow" } } as any });
  const me = await (await http(new Request(SITE + "/api/app", { headers: auth })))!.json();
  expect(me.user).toEqual({ id, login: "app@x.com", name: "Apa", admin: false });
  expect(me.quota).toEqual({ blocked: false, pct: 42 });
  expect(JSON.stringify(me)).not.toContain("420000");
  Access.update(cloud, id, { blocked: true, limit_micros: -1 });
  const after = await (await http(new Request(SITE + "/api/app", { headers: auth })))!.json();
  expect(after.quota).toEqual({ blocked: true, pct: null });

  // through Access.http alone, with a fake gate
  const ctx: any = { chats: new Map(), usage: { balance: async () => {}, quota: () => ({ month: "2026-12", blocked: false, limit: 10, spent: 5, pct: 50 }) } };
  Access.update(cloud, id, { blocked: false });
  const res = await Access.http(cloud, new Request(SITE + "/api/app", { headers: auth }), { id, name: "app@x.com" }, ctx);
  expect((await res!.json()).quota).toEqual({ blocked: false, pct: 50 });
  expect(await Access.http(cloud, new Request(SITE + "/api/other"), null, ctx)).toBeNull();
});

test("fresh: who never wrote is told who Elumem is, once, by the app (/api/code and /api/app)", async () => {
  fresh_fails();
  const id = made("novo@x.com");
  const { code } = Access.issue(cloud, id, "test");
  const out = await (await http(post("/api/code", { code })))!.json();
  expect(out.fresh).toBe(true);
  expect(out.night).toBe(true);
  const auth = { authorization: "Bearer " + out.token };
  const app = async () => (await (await http(new Request(SITE + "/api/app", { headers: auth })))!.json());
  expect(await app()).toMatchObject({ fresh: true, night: true });
  // the hello alone (one entry of Memory.ts's 16 bytes): still fresh
  fs.mkdirSync(DIR + "/users/" + id, { recursive: true });
  fs.writeFileSync(DIR + "/users/" + id + "/main.index", Buffer.alloc(16));
  expect((await app()).fresh).toBe(true);
  // they wrote: not any more
  fs.writeFileSync(DIR + "/users/" + id + "/main.index", Buffer.alloc(32));
  expect((await app()).fresh).toBe(false);
  expect(Access.fresh(id)).toBe(false);
  // signed out: nothing of it
  expect(await (await http(new Request(SITE + "/api/app")))!.json()).not.toHaveProperty("fresh");
});

test("revoke: one session by its sid, then all; triggers clear their info and tokens", () => {
  const id = made("rev@x.com");
  const tokens = [0, 1, 2].map(() => Cloud.session(cloud, { id, name: "rev@x.com" }));
  const hashes = tokens.map((t) => Cloud.hash(t));
  for (const h of hashes) {
    Access.seen(cloud, h, Date.now());
    db.query("insert into fcm_tokens (token, session, user, created, seen) values (?, ?, ?, ?, ?)").run("tok-" + h, h, id, 1, 1);
  }
  db.query("insert into pushes (token, session, user) values (?, ?, ?)").run("a".repeat(64), hashes[0], id);
  const list = Access.sessions(cloud, id);
  expect(list.length).toBe(3);
  expect(list.every((s) => s.fcm === 1 && s.sid.length === 16)).toBe(true);
  expect(Access.revoke(cloud, id, "zz")).toBe(0);
  expect(Access.revoke(cloud, "999", hashes[0].slice(0, 16))).toBe(0);
  expect(Access.revoke(cloud, id, hashes[0].slice(0, 16).toUpperCase())).toBe(1);
  expect(db.query("select 1 from session_info where hash = ?").get(hashes[0])).toBeNull();
  expect(db.query("select 1 from fcm_tokens where session = ?").get(hashes[0])).toBeNull();
  expect(db.query("select 1 from pushes where session = ?").get(hashes[0])).toBeNull();
  expect(Access.sessions(cloud, id).length).toBe(2);
  expect(Access.revoke(cloud, id, null)).toBe(2);
  expect(count("select count(*) n from session_info where user = ?", id)).toBe(0);
  expect(count("select count(*) n from fcm_tokens where user = ?", id)).toBe(0);
  expect(Cloud.who(cloud, new Request(SITE, { headers: { authorization: "Bearer " + tokens[1] } }))).toBeNull();
});

test("the last active admin is neither demoted nor blocked", () => {
  db.query("update members set admin = 0").run();
  const a = made("admin1@x.com", { admin: true });
  expect(Access.is_admin(cloud, { id: a, name: "admin1@x.com" })).toBe(true);
  expect(Access.is_admin(cloud, null)).toBe(false);
  const LAST = { error: "Precisa haver pelo menos um administrador ativo.", status: 409 };
  expect(Access.update(cloud, a, { admin: false })).toEqual(LAST);
  expect(Access.update(cloud, a, { blocked: true })).toEqual(LAST);
  const b = made("admin2@x.com", { admin: true });
  Access.update(cloud, b, { blocked: true });
  expect(Access.update(cloud, a, { admin: false })).toEqual(LAST);
  Access.update(cloud, b, { blocked: false });
  expect(Access.update(cloud, a, { admin: false })).toMatchObject({ admin: false });
  expect(Access.is_admin(cloud, { id: a, name: "admin1@x.com" })).toBe(false);
  expect(Access.update(cloud, b, { admin: false })).toEqual(LAST);
  // a user's deletion takes its member and codes (trigger)
  Access.issue(cloud, a, "test");
  db.query("delete from users where id = ?").run(Number(a));
  expect(db.query("select 1 from members where user = ?").get(Number(a))).toBeNull();
  expect(db.query("select 1 from codes where user = ?").get(Number(a))).toBeNull();
});

test("bootstrap: UNII_ADMIN made admin, one code printed while it has no session, worker 0 only", () => {
  const logs: string[] = [];
  const errors: string[] = [];
  const real = { log: console.log, error: console.error };
  console.log = (...a: any[]) => logs.push(a.join(" "));
  console.error = (...a: any[]) => errors.push(a.join(" "));
  try {
    delete process.env.UNII_ADMIN;
    cloud.billing.start(0, () => true, new Map());
    expect(errors).toEqual(["elumem: UNII_ADMIN não definido: ninguém administra este servidor."]);
    expect(logs).toEqual([]);

    process.env.UNII_ADMIN = "Boss@X.com";
    cloud.billing.start(1, () => true, new Map());
    expect(logs).toEqual([]);
    expect(db.query("select 1 from users where email = ?").get("boss@x.com")).toBeNull();

    // blocked and not admin before: made admin and unblocked
    const id = made("boss@x.com");
    Access.update(cloud, id, { blocked: true });
    cloud.billing.start(0, () => true, new Map());
    expect(logs.length).toBe(1);
    const m = /^elumem: código de acesso do admin boss@x\.com: (\S+) \(vale 7 dias; use em \/admin ou no app\)$/.exec(logs[0]);
    expect(m?.[1]).toMatch(CODE);
    expect(Access.member(cloud, id)).toMatchObject({ admin: true, blocked: false });

    // still no session: a fresh one, the old dead
    cloud.billing.start(0, () => true, new Map());
    expect(logs.length).toBe(2);
    fresh_fails();
    expect(Access.redeem(cloud, m![1], "", "3.3.3.3")).toMatchObject({ status: 400 });
    const code = logs[1].split(": ")[2].split(" ")[0];
    expect("token" in Access.redeem(cloud, code, "Painel", "3.3.3.3")).toBe(true);

    // signed in: nothing printed
    cloud.billing.start(0, () => true, new Map());
    expect(logs.length).toBe(2);
  } finally {
    console.log = real.log;
    console.error = real.error;
    delete process.env.UNII_ADMIN;
  }
});
