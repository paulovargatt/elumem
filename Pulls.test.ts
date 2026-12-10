// Pulls test
// ==========
// `bun test --isolate Pulls.test.ts`. Scheduled reads (Pulls.ts), against
// a local server: when each kind runs next on the user's clock (minutes,
// a day's hour, a weekday's, a month's day past a short month's end);
// the admin's fields checked, the address masked and the headers only by
// name everywhere, a new address forgetting the last read; a read run
// with its headers, a watch's first read kept and an unchanged one (a
// timestamp aside) making nothing, a change and every report an event
// with what changed, a failure counted and said in pt-BR; the secret in
// the address and the headers' values hidden in what is kept, and never
// sent to another site on a redirect; the clock taking each due once, a
// blocked user's never, a report missed for long skipped; events judged
// as a hook's; the admin's routes and their log.

import { afterAll, expect, test } from "bun:test";
import * as fs from "node:fs";
import * as os from "node:os";

const DIR = fs.mkdtempSync(os.tmpdir() + "/elumem-pulls-");

process.env.UNII_DIR = DIR;
process.env.UNII_SITE = "http://127.0.0.1";
delete process.env.UNII_ADMIN;

const { Cloud } = await import("./Cloud.ts");
const { Access } = await import("./Access.ts");
const { Admin } = await import("./Admin.ts");
const { Hooks } = await import("./Hooks.ts");
const { Pulls, LIMITS } = await import("./Pulls.ts");

const cloud = Cloud.open(() => {}, () => {}, async () => null);
const ctx = { usage: { invalidate: () => {} }, chats: new Map() };

const TZ = "America/Sao_Paulo";
const MIN = 60e3;
const HOUR = 36e5;
const SECRET = "q7Zt9xLm2Pw8Kd4Rf6Hs";
const KEY = "Bearer sk_live_9f8e7d6c5b4a3210";

// the admin's system: what it answers, what it was sent
let answer: (req: Request) => Response | Promise<Response> = () => Response.json({ ok: true });
const sent: Array<Record<string, string>> = [];
const server = Bun.serve({ port: 0, hostname: "127.0.0.1", fetch: (req) => (sent.push(Object.fromEntries(req.headers)), answer(req)) });
const BASE = "http://127.0.0.1:" + server.port;
const HOST = "127.0.0.1:" + server.port;
// another site, for redirects: what it was sent
const elsewhere: Array<Record<string, string>> = [];
const other = Bun.serve({ port: 0, hostname: "127.0.0.1", fetch: (req) => (elsewhere.push(Object.fromEntries(req.headers)), Response.json({ moved: true })) });

afterAll(() => {
  server.stop(true);
  other.stop(true);
  cloud.db.close();
  try {
    fs.rmSync(DIR, { recursive: true, force: true });
  } catch {}
});

function member(login: string, admin = false): { id: string; token: string } {
  const m = Access.create(cloud, { login, admin });
  if ("error" in m) {
    throw new Error(m.error);
  }
  return { id: m.id, token: Cloud.session(cloud, { id: m.id, name: login }) };
}

let n = 0;
function made(fields: Record<string, unknown> = {}): { user: string; id: number } {
  const u = member("p" + ++n);
  const out = Pulls.add(cloud, u.id, { name: "Vendas", url: BASE + "/resumo?secret=" + SECRET, every: { kind: "day", at: "08:00" }, ...fields });
  if (typeof out === "string") {
    throw new Error(out);
  }
  return { user: u.id, id: out.id };
}

const events = (user: string) => cloud.db.query("select text, state from hook_events where user = ? order by id").all(Number(user)) as Array<{ text: string; state: string }>;

// a wall time in São Paulo (UTC-3), as ms
const SP = (y: number, m: number, d: number, h: number, min = 0) => Date.UTC(y, m - 1, d, h + 3, min);

test("when each runs next, on the user's clock", () => {
  // 2026-12-09 is a Wednesday
  const now = SP(2026, 12, 9, 10, 0);
  expect(Pulls.next({ kind: "every", minutes: 30 }, now, TZ)).toBe(now + 30 * MIN);
  expect(Pulls.next({ kind: "day", at: "08:00" }, now, TZ)).toBe(SP(2026, 12, 10, 8));
  expect(Pulls.next({ kind: "day", at: "18:30" }, now, TZ)).toBe(SP(2026, 12, 9, 18, 30));
  expect(Pulls.next({ kind: "day", at: "10:00" }, now, TZ)).toBe(SP(2026, 12, 10, 10));
  expect(Pulls.next({ kind: "week", day: 1, at: "08:00" }, now, TZ)).toBe(SP(2026, 12, 14, 8));
  expect(Pulls.next({ kind: "week", day: 3, at: "11:00" }, now, TZ)).toBe(SP(2026, 12, 9, 11));
  expect(Pulls.next({ kind: "month", day: 1, at: "07:00" }, now, TZ)).toBe(SP(2027, 1, 1, 7));
  // the 31st of a month with 28 days: its last day
  expect(Pulls.next({ kind: "month", day: 31, at: "09:00" }, SP(2027, 2, 2, 12), TZ)).toBe(SP(2027, 2, 28, 9));
  // in another zone
  expect(Pulls.next({ kind: "day", at: "08:00" }, now, "Europe/Lisbon")).toBe(Date.UTC(2026, 11, 10, 8));
  // as the panel and the model say it
  expect(Pulls.when({ kind: "every", minutes: 120 })).toBe("a cada 2 h");
  expect(Pulls.when({ kind: "every", minutes: 15 })).toBe("a cada 15 min");
  expect(Pulls.when({ kind: "week", day: 1, at: "08:00" })).toBe("toda segunda-feira às 08:00");
  expect(Pulls.when({ kind: "week", day: 0, at: "08:00" })).toBe("todo domingo às 08:00");
  expect(Pulls.when({ kind: "month", day: 5, at: "09:00" }, true)).toBe("on day 5 of every month at 09:00");
});

test("the admin's fields: checked; the address masked and the headers by name only; a new address forgets the last read", async () => {
  const u = member("fields");
  const ok = { name: "Vendas", url: BASE + "/r?secret=" + SECRET, every: { kind: "day", at: "08:00" } };
  expect(Pulls.add(cloud, u.id, { ...ok, name: "" })).toMatch(/^Dê um nome/);
  expect(Pulls.add(cloud, u.id, { ...ok, url: "ftp://x.test/a" })).toMatch(/^Endereço inválido/);
  expect(Pulls.add(cloud, u.id, { ...ok, every: { kind: "every", minutes: 5 } })).toMatch(/^Quando rodar/);
  expect(Pulls.add(cloud, u.id, { ...ok, every: { kind: "day", at: "25:00" } })).toMatch(/^Quando rodar/);
  expect(Pulls.add(cloud, u.id, { ...ok, every: { kind: "week", day: 7, at: "08:00" } })).toMatch(/^Quando rodar/);
  expect(Pulls.add(cloud, u.id, { ...ok, headers: { Host: "x" } })).toBe("Cabeçalho inválido: \"Host\".");
  expect(Pulls.add(cloud, u.id, { ...ok, headers: { "X Key": "x" } })).toMatch(/^Cabeçalho inválido/);
  expect(Pulls.add(cloud, u.id, { ...ok, headers: { "X-Key": "a\r\nb" } })).toBe("Valor inválido no cabeçalho \"X-Key\".");
  const p = Pulls.add(cloud, u.id, { ...ok, note: "Queda de 20%.", headers: { Authorization: KEY, "X-Api-Key": SECRET } }) as any;
  expect(p).toMatchObject({ name: "Vendas", note: "Queda de 20%.", mode: "judge", url: BASE + "/r?secret=•••", host: HOST, heads: ["Authorization", "X-Api-Key"], every: { kind: "day", at: "08:00" }, fails: 0 });
  expect(p.next).toBeGreaterThan(Date.now());
  const listed = JSON.stringify(Pulls.list(cloud, u.id));
  expect(listed).not.toContain(SECRET);
  expect(listed).not.toContain("sk_live");
  expect(Pulls.label(p)).toBe("\"Vendas\" (" + HOST + ", todo dia às 08:00, o Elumem decide)");
  // a pull is no hook's address: not listed as one, not reachable as one
  expect(Hooks.list(cloud, u.id)).toEqual([]);
  expect(Hooks.get(cloud, u.id, p.id)).toBe(null);
  // changed: an empty address keeps it, the headers stay unless sent
  answer = () => Response.json({ vendas: 10 });
  await Pulls.run(cloud, p.id);
  expect(Pulls.edit(cloud, u.id, p.id, { url: "", every: { kind: "every", minutes: 60 } })).toMatchObject({ url: BASE + "/r?secret=•••", heads: ["Authorization", "X-Api-Key"], every: { kind: "every", minutes: 60 } });
  expect((cloud.db.query("select prev from hooks where id = ?").get(p.id) as any).prev).toBe("vendas: 10");
  // a new address: the last read is forgotten
  expect(Pulls.edit(cloud, u.id, p.id, { url: BASE + "/outro", headers: null })).toMatchObject({ url: BASE + "/outro", heads: [] });
  expect((cloud.db.query("select prev from hooks where id = ?").get(p.id) as any).prev).toBe(null);
  // another user's is not theirs
  const bia = member("fields-bia");
  expect(Pulls.edit(cloud, bia.id, p.id, { name: "x" })).toBe("Busca não encontrada.");
  expect(Pulls.remove(cloud, bia.id, p.id)).toBe(false);
  expect(Pulls.remove(cloud, u.id, p.id)).toBe(true);
});

test("a read: its headers sent; a watch's first read kept, the same (a timestamp aside) nothing, a change an event", async () => {
  const p = made({ every: { kind: "every", minutes: 15 }, headers: { Authorization: KEY } });
  let status = "preparando";
  answer = () => Response.json({ generated_at: new Date().toISOString(), pedido: 42, status });
  sent.length = 0;
  expect(await Pulls.run(cloud, p.id)).toBe("first");
  expect(sent[0].authorization).toBe(KEY);
  expect(events(p.user)).toEqual([]);
  await Bun.sleep(5);
  expect(await Pulls.run(cloud, p.id)).toBe("same");
  expect(events(p.user)).toEqual([]);
  status = "saiu para entrega";
  expect(await Pulls.run(cloud, p.id)).toBe("event");
  const [e] = events(p.user);
  expect(e.state).toBe("new");
  expect(e.text).toMatch(new RegExp("^Read from " + HOST.replace(/\./g, "\\.") + ", every 15 min\\. What changed since its last read \\(\\w+day, [^)]+\\), lines gone \\(-\\) and come \\(\\+\\):\\n- status: preparando\\n\\+ status: saiu para entrega\\n\\nWhat it holds now:\\ngenerated_at: "));
  expect(e.text).toEndWith("\npedido: 42\nstatus: saiu para entrega");
  expect(Pulls.get(cloud, p.user, p.id)).toMatchObject({ count: 1, fails: 0, error: null });
});

test("a report is always an event, with what changed; a failure counts and says why; secrets hidden; no headers to another site", async () => {
  const p = made({ headers: { "X-Api-Key": SECRET } });
  answer = () => Response.json({ hoje: 100, ontem: 90 });
  expect(await Pulls.run(cloud, p.id)).toBe("event");
  expect(events(p.user)[0].text).toBe("Read from " + HOST + ", every day at 08:00. This is its first read: there is nothing to compare with yet.\n\nWhat it holds now:\nhoje: 100\nontem: 90");
  expect(await Pulls.run(cloud, p.id)).toBe("event");
  expect(events(p.user)[1].text).toMatch(/\. Nothing changed since its last read \([^)]+\)\.\n\nWhat it holds now:\nhoje: 100\nontem: 90$/);
  // a failure: counted, said in pt-BR, no event, the last read kept
  answer = () => new Response("", { status: 503 });
  expect(await Pulls.run(cloud, p.id)).toBe("failed");
  expect(await Pulls.run(cloud, p.id)).toBe("failed");
  expect(Pulls.get(cloud, p.user, p.id)).toMatchObject({ fails: 2, error: "O sistema respondeu com erro (HTTP 503)." });
  expect(events(p.user).length).toBe(2);
  answer = () => Response.json({ hoje: 80, ontem: 90 });
  expect(await Pulls.run(cloud, p.id)).toBe("event");
  expect(events(p.user)[2].text).toContain("lines gone (-) and come (+):\n- hoje: 100\n+ hoje: 80\n");
  expect(Pulls.get(cloud, p.user, p.id)).toMatchObject({ fails: 0, error: null });
  // an answer that says the address's secret and a header's value back: hidden
  answer = () => Response.json({ eco: "secret=" + SECRET, key: SECRET });
  await Pulls.run(cloud, p.id);
  const kept = JSON.stringify(cloud.db.query("select text from hook_events union all select prev from hooks").all());
  expect(kept).not.toContain(SECRET);
  expect(kept).toContain("•••");
  // a redirect to another site: followed, without the headers
  answer = () => new Response(null, { status: 302, headers: { location: "http://127.0.0.1:" + other.port + "/x" } });
  elsewhere.length = 0;
  expect(await Pulls.run(cloud, p.id)).toBe("event");
  expect(elsewhere.length).toBe(1);
  expect(elsewhere[0]["x-api-key"]).toBe(undefined);
  // the test changes nothing
  answer = () => Response.json({ hoje: 1 });
  const before = events(p.user).length;
  expect(await Pulls.test(cloud, p.user, p.id)).toEqual({ ok: true, status: 200, bytes: expect.any(Number), ms: expect.any(Number), error: null, text: "hoje: 1" });
  expect(events(p.user).length).toBe(before);
});

test("the clock: each due taken once, its next time from now; a blocked user's never; a report missed for long skipped", async () => {
  answer = () => Response.json({ x: Math.random() });
  const now = Date.now();
  const due = made({ every: { kind: "every", minutes: 15 } });
  const blocked = made({ every: { kind: "every", minutes: 15 } });
  const late = made({ every: { kind: "day", at: "08:00" } });
  Access.update(cloud, blocked.user, { blocked: true });
  for (const [id, at] of [[due.id, now - MIN], [blocked.id, now - MIN], [late.id, now - 5 * HOUR]]) {
    cloud.db.query("update hooks set next = ? where id = ?").run(at, id);
  }
  const mine = (u: string) => [due.user, blocked.user, late.user].includes(u);
  expect(Pulls.due(cloud, now, mine).sort()).toEqual([due.id, late.id].sort());
  expect(Pulls.claim(cloud, due.id, now)).toBe(true);
  expect(Pulls.claim(cloud, due.id, now)).toBe(false);
  expect((cloud.db.query("select next from hooks where id = ?").get(due.id) as any).next).toBe(now + 15 * MIN);
  // missed by 5 h: not run, its next time set
  expect(Pulls.claim(cloud, late.id, now)).toBe(false);
  expect((cloud.db.query("select next from hooks where id = ?").get(late.id) as any).next).toBeGreaterThan(now);
  // the clock runs what is due
  cloud.db.query("update hooks set next = ? where id = ?").run(now - MIN, due.id);
  const stop = Pulls.start(cloud, mine, 20);
  await Bun.sleep(200);
  stop();
  expect((cloud.db.query("select ran from hooks where id = ?").get(due.id) as any).ran).toBeGreaterThan(0);
  expect((cloud.db.query("select ran from hooks where id = ?").get(blocked.id) as any).ran).toBe(null);
});

test("a read's event is judged as a hook's: what the call reads says it was read on its schedule", async () => {
  const p = made({ note: "Queda de 20% nas vendas." });
  answer = () => Response.json({ hoje: 100 });
  await Pulls.run(cloud, p.id, Date.now() - MIN);
  const batch = Hooks.ready(cloud, p.user);
  expect(batch.map((e) => [e.kind, e.name])).toEqual([["pull", "Vendas"]]);
  expect(Hooks.ask(cloud, p.user, batch, Date.now(), TZ)).toMatch(/## 1 · from "Vendas", [^\n]+ · read on its schedule\nWhat matters from it, in the admin's words: Queda de 20% nas vendas\.\nWhat it sent:\nRead from /);
  expect(Hooks.settle(cloud, p.user, batch, { tell: [batch[0].id], night: [], message: "Vendas de hoje: R$ 100." })).toBe("Vendas de hoje: R$ 100.");
  expect(Hooks.show(cloud, p.user, Date.now(), TZ)).toContain("from \"Vendas\" (you told them):\n  Read from ");
});

async function admin(token: string | null, path: string, body?: unknown): Promise<Response> {
  const headers: Record<string, string> = {};
  if (token !== null) {
    headers.authorization = "Bearer " + token;
  }
  if (body !== undefined) {
    headers["content-type"] = "application/json";
  }
  const req = new Request("http://127.0.0.1" + path, { method: body === undefined ? "GET" : "POST", headers, body: body === undefined ? undefined : JSON.stringify(body) });
  return (await Admin.http(cloud, req, Cloud.who(cloud, req), ctx as any))!;
}

test("the admin's routes: theirs alone; never the secret nor a header's value; test, run now, changed, gone; the log", async () => {
  const boss = member("paulo-pulls", true);
  const ana = member("ana-pulls");
  const base = "/api/admin/users/" + ana.id + "/pulls";
  const body = { name: "Vendas", url: BASE + "/r?secret=" + SECRET, headers: { Authorization: KEY }, every: { kind: "week", day: 1, at: "08:00" }, note: "Queda.", mode: "always" };
  expect((await admin(null, base, body)).status).toBe(401);
  expect((await admin(ana.token, base, body)).status).toBe(403);
  expect((await admin(boss.token, "/api/admin/users/999999/pulls", body)).status).toBe(404);
  expect((await admin(boss.token, base, { ...body, url: "nada" })).status).toBe(400);
  const res = await admin(boss.token, base, body);
  const text = await res.text();
  expect(res.status).toBe(200);
  expect(text).not.toContain(SECRET);
  expect(text).not.toContain("sk_live");
  const { pull } = JSON.parse(text);
  expect(pull).toMatchObject({ name: "Vendas", heads: ["Authorization"], every: { kind: "week", day: 1, at: "08:00" }, mode: "always" });
  // the detail
  const detail = await (await admin(boss.token, "/api/admin/users/" + ana.id)).text();
  expect(JSON.parse(detail).pulls).toMatchObject([{ id: pull.id, url: BASE + "/r?secret=•••" }]);
  expect(detail).not.toContain(SECRET);
  expect(detail).not.toContain("sk_live");
  // test: nothing kept; run now: an event
  answer = () => Response.json({ vendas: 5 });
  expect(await (await admin(boss.token, base + "/test", { pull: pull.id })).json()).toMatchObject({ ok: true, text: "vendas: 5" });
  expect(events(ana.id)).toEqual([]);
  expect(await (await admin(boss.token, base + "/run", { pull: pull.id })).json()).toMatchObject({ came: "event", pull: { count: 1 } });
  expect(events(ana.id).length).toBe(1);
  // changed, a failed one said in pt-BR
  expect((await (await admin(boss.token, base + "/edit", { pull: pull.id, mode: "night", headers: null })).json()).pull).toMatchObject({ mode: "night", heads: [] });
  answer = () => new Response("", { status: 500 });
  expect(await (await admin(boss.token, base + "/test", { pull: pull.id })).json()).toMatchObject({ ok: false, status: 500, error: "O sistema respondeu com erro (HTTP 500)." });
  expect((await admin(boss.token, base + "/edit", { pull: 999999, mode: "night" })).status).toBe(404);
  expect((await admin(boss.token, base + "/delete", { pull: pull.id })).status).toBe(200);
  expect((await admin(boss.token, base + "/delete", { pull: pull.id })).status).toBe(404);
  expect(events(ana.id)).toEqual([]);
  const log = (cloud.db.query("select what from admin_log order by rowid").all() as Array<{ what: string }>).map((r) => r.what);
  expect(log).toContain("criou a busca agendada \"Vendas\" (" + HOST + ", toda segunda-feira às 08:00, sempre avisa) de ana-pulls");
  expect(log).toContain("rodou agora a busca agendada \"Vendas\" (" + HOST + ", toda segunda-feira às 08:00, sempre avisa) de ana-pulls");
  expect(log).toContain("mudou a busca agendada \"Vendas\" (" + HOST + ", toda segunda-feira às 08:00, só à noite) de ana-pulls (sem cabeçalhos)");
  expect(log).toContain("apagou a busca agendada \"Vendas\" (" + HOST + ", toda segunda-feira às 08:00, só à noite) de ana-pulls");
  expect(log.join("\n")).not.toContain(SECRET);
  expect(LIMITS.least).toBe(15);
});
