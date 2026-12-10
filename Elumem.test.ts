// Elumem test
// ===========
// `bun test --isolate Elumem.test.ts`. The composition (Elumem.ts) and
// its migrations: on an upstream-shaped cloud.db with users, twice (the
// second a no-op; members backfilled once, by a named step); processes
// opening one cloud.db at once (each queues for the write lock);
// upstream's positional inserts (Cloud.login, a phone's text push
// token) still fitting their tables; the billing a free one's shape
// (bills false, no credits, no data), sign-in finding accounts only;
// the admin's routes reached (Admin.ts), other paths passed by; the ops
// CLI (Cli.ts) on the same db.

import { afterAll, expect, test } from "bun:test";
import { Database } from "bun:sqlite";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-elumem-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Billing } = await import("./Billing.ts");
const { Elumem } = await import("./Elumem.ts");
const { Admin } = await import("./Admin.ts");
const { Access } = await import("./Access.ts");
const { Cli } = await import("./Cli.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);

const extra: string[] = [];

afterAll(() => {
  cloud.db.close();
  for (const dir of [DIR, ...extra]) {
    try {
      fs.rmSync(dir, { recursive: true, force: true });
    } catch {}
  }
});

// Cloud.ts's SCHEMA, as upstream ships it (a cloud.db before Elumem)
const UPSTREAM = `
create table if not exists sessions (hash text primary key, id text not null, name text not null);
create index if not exists sessions_id on sessions (id);
create table if not exists tickets  (hash text primary key, data text not null, expires integer not null);
create table if not exists asks     (net text not null, at integer not null);
create index if not exists asks_net on asks (net, at);
create table if not exists users    (id integer primary key autoincrement, email text unique not null);
create table if not exists pushes   (token text primary key, session text not null, user text not null);
create index if not exists pushes_user on pushes (user);
create trigger if not exists pushes_go after delete on sessions begin delete from pushes where session = old.hash; end;
create table if not exists acts     (user text not null, id text not null, ans text not null, at integer not null, primary key (user, id));
create index if not exists acts_big on acts (at) where ans <> '{}';
`;

const TABLES = ["admin_log", "apps", "code_fails", "codes", "elumem_migrations", "fcm_tokens", "firings", "hook_events", "hooks", "members", "mornings", "nights", "offer_apps", "offers", "reminders", "session_info", "settings", "usage", "zones"];
const TRIGGERS = ["fcm_tokens_go", "hook_events_go", "hooks_go", "members_go", "mornings_go", "nights_go", "offers_go", "pushes_go", "reminders_go", "session_info_go"];

function names(db: Database, type: string): string[] {
  return (db.query("select name from sqlite_master where type = ? order by name").all(type) as any[]).map((r) => r.name);
}

test("migrate: an upstream cloud.db, twice; members backfilled once", () => {
  const db = new Database(":memory:");
  db.exec(UPSTREAM);
  db.query("insert into users (email) values (?), (?)").run("a@x.com", "b@x.com");
  db.query("insert into sessions values (?, ?, ?)").run("h1", "1", "a@x.com");
  const upstream = db.query("select sql from sqlite_master where tbl_name in ('users', 'sessions', 'pushes', 'acts', 'tickets', 'asks') order by name").all();
  Elumem.migrate(db);
  for (const t of TABLES) {
    expect(names(db, "table")).toContain(t);
  }
  expect(names(db, "trigger")).toEqual(TRIGGERS);
  const members = () => db.query("select user, name, admin, blocked, limit_micros, note from members order by user").all();
  expect(members()).toEqual([
    { user: 1, name: "", admin: 0, blocked: 0, limit_micros: null, note: "" },
    { user: 2, name: "", admin: 0, blocked: 0, limit_micros: null, note: "" },
  ]);
  expect(db.query("select name from elumem_migrations").all()).toEqual([{ name: "2026-12-members-backfill" }]);
  // again: nothing; a user made since is not backfilled (the step ran)
  db.query("insert into users (email) values (?)").run("c@x.com");
  Elumem.migrate(db);
  expect(members().length).toBe(2);
  expect(db.query("select count(*) n from elumem_migrations").get()).toEqual({ n: 1 });
  // upstream's tables untouched
  expect(db.query("select sql from sqlite_master where tbl_name in ('users', 'sessions', 'pushes', 'acts', 'tickets', 'asks') and type <> 'trigger' order by name").all())
    .toEqual((upstream as any[]).filter((r) => !/trigger/i.test(r.sql)));
  // Admin.SCHEMA's table
  expect(Admin.SCHEMA).toContain("create table if not exists admin_log");
  db.close();
});

test("upstream's positional inserts still fit (Cloud.login, a text push token)", async () => {
  const m = Access.create(cloud, { login: "pos@x.com" });
  if ("error" in m) {
    throw new Error(m.error);
  }
  Cloud.login(cloud, { id: m.id, name: m.login }, "h-pos");
  expect(cloud.db.query("select id, name from sessions where hash = ?").get("h-pos")).toEqual({ id: m.id, name: "pos@x.com" });
  const token = Cloud.session(cloud, { id: m.id, name: m.login });
  const req = new Request("http://127.0.0.1/api/push", { method: "POST", headers: { authorization: "Bearer " + token }, body: "ef".repeat(40) });
  expect(await (await Cloud.http(cloud, req))!.json()).toEqual({ ok: true });
  expect(cloud.db.query("select user from pushes where token = ?").get("ef".repeat(40))).toEqual({ user: m.id });
  // a session's deletion takes its info, FCM tokens and pushes (triggers)
  Access.seen(cloud, Cloud.hash(token));
  cloud.db.query("insert into fcm_tokens values (?, ?, ?, 1, 1)").run("t-pos", Cloud.hash(token), m.id);
  Cloud.leave(cloud, { id: m.id, name: m.login });
  for (const table of ["session_info", "fcm_tokens", "pushes"]) {
    expect(cloud.db.query("select count(*) n from " + table + " where user = ?").get(m.id)).toEqual({ n: 0 });
  }
});

test("processes opening one cloud.db at once each migrate in turn", async () => {
  const dir = fs.mkdtempSync(os.tmpdir() + "/elumem-open-");
  extra.push(dir);
  // in WAL already, as the supervisor's open leaves it before any worker
  // starts (Server.ts Main.supervise): upstream's switch to WAL (Disk.db)
  // is no migration and may answer SQLITE_BUSY to processes racing it
  const seed = new Database(dir + "/cloud.db");
  seed.exec("pragma journal_mode = wal;");
  seed.exec(UPSTREAM);
  seed.query("insert into users (email) values ('a@x.com'), ('b@x.com'), ('c@x.com')").run();
  seed.close();
  const script = `const { Cloud } = await import(${JSON.stringify(import.meta.dir + "/Cloud.ts")});
const c = Cloud.open(() => {}, () => {}, async () => null);
console.log(JSON.stringify(c.db.query("select count(*) n from members").get()));
c.db.close();`;
  fs.writeFileSync(dir + "/open.ts", script);
  const procs = [0, 1, 2, 3].map(() => Bun.spawn([process.execPath, dir + "/open.ts"], { env: { ...process.env, UNII_DIR: dir }, stdout: "pipe", stderr: "pipe" }));
  const outs = await Promise.all(procs.map(async (p) => ({ code: await p.exited, out: await new Response(p.stdout).text(), err: await new Response(p.stderr).text() })));
  for (const o of outs) {
    expect(o.err).toBe("");
    expect(o.code).toBe(0);
    expect(JSON.parse(o.out.trim())).toEqual({ n: 3 });
  }
  // in this process too: a second open of the same file
  const db = new Database(dir + "/cloud.db");
  expect(db.query("select count(*) n from elumem_migrations").get()).toEqual({ n: 1 });
  db.close();
}, 30000);

test("the billing: a free one's shape; sign-in finds accounts, never makes one", async () => {
  const b = Billing.open(cloud);
  expect(b.bills).toBe(false);
  expect(b.github).toBeNull();
  expect(b.credits("1")).toBeNull();
  expect(await b.data({ id: "1", name: "x" })).toEqual({});
  expect(await b.owing("1")).toBeNull();
  expect(b.refuse("u1", 0)).toBeNull();
  const users = cloud.db.query("select count(*) n from users").get();
  expect(await b.account("new@x.com", null, new Request("http://127.0.0.1/"))).toBeNull();
  expect(cloud.db.query("select count(*) n from users").get()).toEqual(users);
  const m = Access.create(cloud, { login: "acct@x.com" }) as any;
  expect(await b.account("acct@x.com", null, new Request("http://127.0.0.1/"))).toEqual({ id: m.id, name: "acct@x.com" });
  // upstream's /api/me as before
  const token = Cloud.session(cloud, { id: m.id, name: m.login });
  expect(await (await Cloud.http(cloud, new Request("http://127.0.0.1/api/me", { headers: { authorization: "Bearer " + token } })))!.json())
    .toEqual({ id: m.id, name: "acct@x.com", bills: false, credits: null });
  // a wallet that pays (every request is gated and written down)
  const wallet = b.wallet({ user: m.id, mem: { hold: [null, null] } as any, batch: () => null, told: () => {}, rest: () => {} });
  expect(typeof wallet.pay).toBe("function");
  expect(wallet.booked()).toBe(0);
  expect(wallet.changed()).toBeNull();
});

test("the admin's routes are Admin.ts's; other paths pass by", async () => {
  const res = await cloud.billing.http(new Request("http://127.0.0.1/api/admin/me"), null);
  expect(res?.status).toBe(401);
  expect(await cloud.billing.http(new Request("http://127.0.0.1/nothing"), null)).toBeNull();
});

test("Cli: add, code, list, block, unblock, backup", () => {
  const lines: string[] = [];
  const run = (...args: string[]) => {
    lines.length = 0;
    return Cli.run(cloud, args, (l) => lines.push(l));
  };
  expect(run()).toBe(1);
  expect(lines[0]).toStartWith("uso: bun Cli.ts");
  expect(run("add", "Bia", "Beatriz", "Souza", "--admin")).toBe(0);
  expect(lines[0]).toMatch(/^Criado: bia \(admin\), id \d+\.$/);
  const code = /: (\w{4}-\w{4}) /.exec(lines[1])![1];
  expect(Access.member(cloud, /id (\d+)/.exec(lines[0])![1])).toMatchObject({ name: "Beatriz Souza", admin: true });
  expect(run("add", "bia")).toBe(1);
  expect(lines).toEqual(["Esse login já existe."]);
  expect(run("code", "BIA")).toBe(0);
  expect(lines[1]).toContain("Seu código do Elumem: ");
  expect("error" in Access.redeem(cloud, code, "", "4.4.4.4")).toBe(true);
  expect(run("code", "ninguem")).toBe(1);
  expect(run("list")).toBe(0);
  expect(lines[0].split("\t")[1]).toBe("login");
  expect(lines.some((l) => l.includes("\tbia\tBeatriz Souza\tadmin\tcódigo pendente\tpadrão\t0"))).toBe(true);
  expect(run("block", "pos@x.com")).toBe(0);
  expect(Access.account(cloud, "pos@x.com")).toBeNull();
  expect(run("unblock", "pos@x.com")).toBe(0);
  expect(Access.account(cloud, "pos@x.com")).not.toBeNull();
  const file = DIR + "/backup/copy.db";
  expect(run("backup", file)).toBe(0);
  const copy = new Database(file);
  expect(copy.query("select count(*) n from users where email = 'bia'").get()).toEqual({ n: 1 });
  copy.close();
  expect(run("backup", file)).toBe(1);
  expect(lines[0]).toContain("já existe");
});
