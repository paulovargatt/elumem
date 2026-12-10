// Admin
// =====
// The admin's page and routes. GET /admin serves web/admin.html (a text
// import, so `bun build --compile` embeds it; no-store), signed in or
// not: the page asks /api/admin/me and shows the code sign-in on 401 or
// 403. Every /api/admin/* asks the db whether its user is an admin now
// (members: admin and not blocked), so a demotion acts at once; signed
// out 401, not an admin 403. A mutation is a POST of JSON (another
// origin can't send one without a preflight; Server.ts's Sec-Fetch-Site
// guard is the first wall, SameSite=Lax the cookie's).
//
// Users are Access's (members, codes, sessions), usage the ledger's
// aggregates (Usage.ts, BRT months), the provider, keys and models
// Settings' (a secret leaves only masked), push Push's, what Elumem is
// told of a user Brief's and Source's (an address leaves only masked),
// the addresses other systems tell of a user through Hooks' (a token
// leaves once, as it is made, and a secret never), and the systems Elumem
// reads on a schedule Pulls' (an address leaves only masked, headers only
// by their names).
// A change to a user (blocked, limit) or to the default limit is told to
// the gate (ctx.usage.invalidate), so it acts on the next request and a
// block stops a running turn. A revoke ends sessions (triggers drop their info
// and push tokens) and closes their sockets loaded here. A delete waits
// till the user's chat is let go here (409, its sessions ended so it soon
// is), then closes the account (Cloud.close) and removes their folder;
// their ledger rows stay, shown as "(apagado)". Every change is written
// to admin_log in pt-BR, by the admin's login, a secret by its hint only.

import * as fs from "node:fs";
import type { Member } from "./Access.ts";
import type { Accounts, Ctx } from "./Elumem.ts";
import type { Totals } from "./Usage.ts";
import { Access } from "./Access.ts";
import { Billing } from "./Billing.ts";
import { Brief } from "./Brief.ts";
import { Hooks } from "./Hooks.ts";
import { Pulls } from "./Pulls.ts";
import { Cloud, type User } from "./Cloud.ts";
import { Provider } from "./Provider.ts";
import { Push } from "./Push.ts";
import { Remind } from "./Remind.ts";
import { Settings } from "./Settings.ts";
import { Source } from "./Source.ts";
import { brt_day, brt_month, Usage } from "./Usage.ts";
import * as config from "./Config.ts";
import ADMIN_HTML from "./web/admin.html" with { type: "text" };

// Types
// =====

// a user as the page lists them: the member, the limit that applies (-1:
// none), when last seen (a session's, else a request's; null: never),
// their sessions and push tokens, a pending code's end, what they spent
// (micro-USD) today, in 7 days, in the month, the month's requests, the
// share of the limit spent (null: none)
export type Row = {
  id: string; login: string; name: string; admin: boolean; blocked: boolean; limit_micros: number | null; effective_limit: number;
  note: string; created: number; last_seen: number | null; sessions: number; fcm_tokens: number; code_expires: number | null;
  today_micros: number; week_micros: number; month_micros: number; month_requests: number; pct: number | null;
};

// a route's call: the admin (checked), the request's URL, the user in
// the path (canonical: no leading zero, a safe integer, so it is the
// same key in the db, ctx.chats and the gate), the body (a POST's JSON)
type Call = { cloud: Accounts; req: Request; url: URL; me: Member; ctx: Ctx; id: string; body: any };

type Route = [method: "GET" | "POST", path: RegExp, run: (x: Call) => Promise<Response> | Response];

// a socket of a chat (Server.ts Sock): its session's hash
type Sock = { data?: { who?: string }; close: (code?: number, reason?: string) => void };

// Constants
// =========

const API = "/api/admin/";

const DAY = 864e5;

// a body's most bytes (a Firebase file is a few KB)
const BODY_MAX = 1 << 20;

const SID = /^[0-9a-f]{16,64}$/i;
const MONTH = /^\d{4}-(0[1-9]|1[0-2])$/;

const SIGN_IN   = "Entre primeiro.";
const NOT_ADMIN = "Só o administrador pode fazer isso.";
const UNKNOWN   = "Usuário não encontrado.";
const BAD_LOGIN = "Login inválido: use letras minúsculas, números e . _ @ + -";
const OPEN      = "O chat ainda está aberto; tente de novo em alguns segundos.";
const TEST_TEXT = "Teste de notificação do Elumem";

// the page's headers: never kept, never framed
const PAGE = {
  "content-type"            : "text/html; charset=utf-8",
  "cache-control"           : "no-store",
  "x-frame-options"         : "DENY",
  "content-security-policy" : "frame-ancestors 'none'",
  "referrer-policy"         : "same-origin",
};

// a setting's name in the log
const NAMES: Record<string, string> = {
  "openrouter.pin"    : "fixar no provedor Anthropic",
  "openrouter.web"    : "a busca na web da OpenRouter",
  "openrouter.slugs"  : "os nomes na OpenRouter",
  "voice.transcriber" : "a transcrição",
  "models.offer"      : "os modelos oferecidos",
  "models.pick"       : "o modelo padrão",
  "models.compactor"  : "o modelo dos resumos",
  "fx.brl"            : "a cotação do dólar",
  "fcm.package"       : "o pacote Android do push",
  "fcm.style"         : "o estilo do push",
};

const KEYS: Record<string, string> = { anthropic: "Anthropic", openrouter: "OpenRouter", openai: "OpenAI" };

// /api/admin/<path>, by method
const ROUTES: Route[] = [
  ["GET",  /^me$/,                       (x) => admin_json({ id: x.me.id, login: x.me.login, name: Access.display(x.me) })],
  ["GET",  /^overview$/,                 (x) => admin_overview(x)],
  ["GET",  /^users$/,                    (x) => admin_json({ default_limit_micros: Settings.get().limit ?? -1, users: Admin.rows(x.cloud) })],
  ["POST", /^users$/,                    (x) => admin_create(x)],
  ["GET",  /^users\/([1-9]\d{0,14})$/,         (x) => admin_user(x)],
  ["POST", /^users\/([1-9]\d{0,14})$/,         (x) => admin_update(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/brief$/,  (x) => admin_brief(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/source$/, (x) => admin_source(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/source\/test$/, (x) => admin_source_test(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/hooks$/,        (x) => admin_hook_add(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/hooks\/edit$/,   (x) => admin_hook_edit(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/hooks\/rotate$/, (x) => admin_hook_rotate(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/hooks\/delete$/, (x) => admin_hook_delete(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/pulls$/,        (x) => admin_pull_add(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/pulls\/edit$/,   (x) => admin_pull_edit(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/pulls\/test$/,   (x) => admin_pull_test(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/pulls\/run$/,    (x) => admin_pull_run(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/pulls\/delete$/, (x) => admin_pull_delete(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/code$/,   (x) => admin_code(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/revoke$/, (x) => admin_revoke(x)],
  ["POST", /^users\/([1-9]\d{0,14})\/delete$/, (x) => admin_delete(x)],
  ["GET",  /^settings$/,                 () => admin_json(Settings.admin())],
  ["POST", /^settings$/,                 (x) => admin_settings(x)],
  ["POST", /^provider\/test$/,           (x) => admin_test(x)],
  ["GET",  /^openrouter\/credit$/,       async () => admin_json(await Provider.credit())],
  ["POST", /^push$/,                     (x) => admin_push(x)],
  ["POST", /^push\/test$/,               (x) => admin_push_test(x)],
  ["GET",  /^log$/,                      (x) => admin_log(x)],
  ["GET",  /^usage\.csv$/,               (x) => admin_csv(x)],
];

// Admin
// =====

export namespace Admin {

  export const SCHEMA = `
create table if not exists admin_log (
  at   integer not null,
  by   text    not null,
  what text    not null
);
create index if not exists admin_log_at on admin_log (at);
`;

  // /admin and /api/admin/* (null: neither)
  export async function http(cloud: Accounts, req: Request, user: User | null, ctx: Ctx): Promise<Response | null> {
    const url = new URL(req.url);
    const path = url.pathname;
    if (path === "/admin" || path === "/admin/") {
      return req.method === "GET" ? new Response(ADMIN_HTML, { headers: PAGE }) : admin_error(405, "Use GET.");
    }
    if (!path.startsWith(API)) {
      return null;
    }
    if (user === null) {
      return admin_error(401, SIGN_IN);
    }
    const me = Access.member(cloud, user.id);
    if (me === null || !me.admin || me.blocked) {
      return admin_error(403, NOT_ADMIN);
    }
    const rest = path.slice(API.length);
    const found = ROUTES.filter(([, re]) => re.test(rest));
    const route = found.find(([method]) => method === req.method);
    if (route === undefined) {
      return found.length > 0 ? admin_error(405, "Use " + found.map(([m]) => m).join(" ou ") + ".") : admin_error(404, "Rota não encontrada.");
    }
    let body: any = {};
    if (req.method === "POST") {
      const got = await admin_body(req);
      if (got instanceof Response) {
        return got;
      }
      body = got;
    }
    try {
      return await route[2]({ cloud, req, url, me, ctx, id: route[1].exec(rest)?.[1] ?? "", body });
    } catch (err: any) {
      console.error("admin: " + req.method + " " + path + ": " + (err?.stack ?? err));
      return admin_error(500, "Erro no servidor. Os detalhes estão no log (journalctl -u elumem).");
    }
  }

  // a line in the admin's history; never throws (what it tells is done)
  export function log(db: Accounts["db"], by: string, what: string): void {
    try {
      db.query("insert into admin_log (at, by, what) values (?, ?, ?)").run(Date.now(), by ?? "", what);
    } catch (err: any) {
      console.error("admin: log: " + (err?.message ?? err));
    }
  }

  // every user as the page lists them
  export function rows(cloud: Accounts, now = Date.now()): Row[] {
    const db = cloud.db;
    const def = Settings.get().limit;
    const spent = new Map(Usage.users(db, now).map((u) => [u.id, u]));
    const by = (sql: string, ...args: any[]) => new Map((db.query(sql).all(...args) as Array<{ k: string | number; n: number | null }>).map((r) => [String(r.k), r.n ?? 0]));
    const sessions = by("select id k, count(*) n from sessions group by id");
    const seen     = by("select user k, max(last_seen) n from session_info group by user");
    const tokens   = by("select user k, count(*) n from fcm_tokens group by user");
    const codes    = by("select user k, max(expires) n from codes where expires >= ? group by user", now);
    return Access.members(cloud).map((m) => {
      const u = spent.get(m.id);
      const own = m.limit_micros !== null ? m.limit_micros : def;
      const limit = own === null || own < 0 ? -1 : own;
      const month = u?.month_micros ?? 0;
      const last = Math.max(seen.get(m.id) ?? 0, u?.last_at ?? 0);
      return {
        id              : m.id,
        login           : m.login,
        name            : m.name,
        admin           : m.admin,
        blocked         : m.blocked,
        limit_micros    : m.limit_micros,
        effective_limit : limit,
        note            : m.note,
        created         : m.created,
        last_seen       : last > 0 ? last : null,
        sessions        : sessions.get(m.id) ?? 0,
        fcm_tokens      : tokens.get(m.id) ?? 0,
        code_expires    : codes.get(m.id) || null,
        today_micros    : u?.today_micros ?? 0,
        week_micros     : u?.week_micros ?? 0,
        month_micros    : month,
        month_requests  : u?.month_requests ?? 0,
        pct             : limit < 0 ? null : limit === 0 ? 100 : Math.round((100 * month) / limit),
      };
    });
  }

  export function row(cloud: Accounts, id: string): Row | null {
    return Admin.rows(cloud).find((r) => r.id === id) ?? null;
  }

}

// Routes
// ======

function admin_overview(x: Call): Response {
  const db = x.cloud.db;
  const now = Date.now();
  const n = Number.parseInt(x.url.searchParams.get("days") ?? "", 10);
  const days = Number.isFinite(n) ? Math.min(90, Math.max(7, n)) : 30;
  const month = brt_month(now);
  const since = month + "-01";
  const s = Settings.admin();
  const names = new Map(Access.members(x.cloud).map((m) => [m.id, Access.display(m)]));
  return admin_json({
    month,
    totals      : { today: Usage.totals(db, brt_day(now)), week: Usage.totals(db, brt_day(now - 6 * DAY)), month: Usage.totals(db, since) },
    series      : Usage.series(db, days, undefined, now),
    by_model    : Usage.by_model(db, since),
    by_kind     : Usage.by_kind(db, since),
    top_users   : Usage.top(db, since, 5).map((t) => ({ id: t.user, name: names.get(t.user) ?? "(apagado)", micros: t.micros })),
    cache_ratio : Usage.cache_ratio(db, since),
    provider    : { mode: s.mode, pin: s.pin, voice: s.voice, keys: s.keys },
    fx_brl      : s.fx_brl,
    backup      : admin_backup(),
  });
}

// how the last backup to outside the machine went, as its script left it
// (deploy/vm/backup.sh: backup/last.json in the data dir): when, whether
// it worked, and the step it stopped at. null: none was ever made here
function admin_backup(): { at: number; ok: boolean; step: string } | null {
  try {
    const got = JSON.parse(fs.readFileSync(config.DIR + "/backup/last.json", "utf8"));
    const at = Number(got?.at);
    return Number.isFinite(at) && at > 0 ? { at, ok: got.ok === true, step: String(got.step ?? "").slice(0, 40) } : null;
  } catch {
    return null;
  }
}

function admin_create(x: Call): Response {
  const b = x.body;
  if (typeof b.login !== "string") {
    return admin_error(400, BAD_LOGIN);
  }
  const m = Access.create(x.cloud, { login: b.login, name: b.name, admin: b.admin, limit_micros: b.limit_micros, note: b.note });
  if ("error" in m) {
    return admin_error(m.status, m.error);
  }
  const code = Access.issue(x.cloud, m.id, x.me.login);
  Admin.log(x.cloud.db, x.me.login, "criou o usuário " + m.login + (m.admin ? " (administrador)" : "") + " e gerou um código de acesso");
  return admin_json({ user: Admin.row(x.cloud, m.id), code });
}

function admin_user(x: Call): Response {
  const user = Admin.row(x.cloud, x.id);
  if (user === null) {
    return admin_error(404, UNKNOWN);
  }
  const db = x.cloud.db;
  const now = Date.now();
  const month = brt_month(now);
  const since = month + "-01";
  const usage = {
    today      : Usage.totals(db, brt_day(now), undefined, x.id),
    week       : Usage.totals(db, brt_day(now - 6 * DAY), undefined, x.id),
    month      : Usage.totals(db, since, undefined, x.id),
    prev_month : Usage.totals(db, admin_prev(month) + "-01", since, x.id),
  } satisfies Record<string, Totals>;
  return admin_json({
    user,
    usage,
    by_kind  : Usage.by_kind(db, since, x.id),
    by_model : Usage.by_model(db, since, x.id),
    series   : Usage.series(db, 30, x.id, now),
    sessions : Access.sessions(x.cloud, x.id),
    code     : Access.pending(x.cloud, x.id),
    brief    : Brief.load(Brief.dir(x.id)),
    brief_max: Brief.MAX,
    source   : Source.mask(Source.load(Source.dir(x.id))) || null,
    source_at: Source.last(Source.dir(x.id)),
    hooks    : Hooks.list(x.cloud, x.id),
    pulls    : Pulls.list(x.cloud, x.id),
  });
}

function admin_update(x: Call): Response {
  const was = Access.member(x.cloud, x.id);
  if (was === null) {
    return admin_error(404, UNKNOWN);
  }
  const patch: Record<string, unknown> = {};
  for (const key of ["name", "admin", "blocked", "limit_micros", "note"]) {
    if (x.body[key] !== undefined) {
      patch[key] = x.body[key];
    }
  }
  const m = Access.update(x.cloud, x.id, patch as any);
  if ("error" in m) {
    return admin_error(m.status, m.error);
  }
  x.ctx.usage.invalidate(x.id);
  for (const what of admin_changes(was, m)) {
    Admin.log(x.cloud.db, x.me.login, what);
  }
  return admin_json({ user: Admin.row(x.cloud, x.id) });
}

// what the admin tells Elumem about a user (Brief.ts): read at the start
// of their next turn's message
function admin_brief(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const why = Brief.set(Brief.dir(m.id), x.body.text);
  if (why !== null) {
    return admin_error(400, why);
  }
  const brief = Brief.load(Brief.dir(m.id));
  Admin.log(x.cloud.db, x.me.login, (brief === "" ? "apagou" : "escreveu") + " o que o Elumem sabe de " + m.login + " pelo admin" + (brief === "" ? "" : " (" + Buffer.byteLength(brief) + " bytes)"));
  return admin_json({ brief });
}

// where the admin's own system keeps live data about a user (Source.ts):
// set, replaced or cleared (empty); it answers, and logs, only masked
function admin_source(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const why = Source.set(Source.dir(m.id), x.body.url);
  if (why !== null) {
    return admin_error(400, why);
  }
  const url = Source.load(Source.dir(m.id));
  Admin.log(x.cloud.db, x.me.login, url === null ? "removeu a fonte de dados de " + m.login : "definiu a fonte de dados de " + m.login + " (" + Source.host(url) + ")");
  return admin_json({ source: Source.mask(url) || null, source_at: null });
}

// a fetch of it now: status, size, time, the start of what the model reads
async function admin_source_test(x: Call): Promise<Response> {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const got = await Source.test(Source.dir(m.id), Remind.zone(x.cloud, m.id));
  return got === null ? admin_error(400, "Nenhuma fonte de dados definida para esta pessoa.") : admin_json(got);
}

// an address another system tells Elumem of a user through (Hooks.ts):
// made, with its token this once (the page makes the address of it)
function admin_hook_add(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const made = Hooks.add(x.cloud, m.id, x.body);
  if (typeof made === "string") {
    return admin_error(400, made);
  }
  Admin.log(x.cloud.db, x.me.login, "criou o endereço de avisos " + Hooks.label(made.hook) + " de " + m.login);
  return admin_json({ hook: made.hook, path: "/api/hook/" + made.token });
}

// its name, words, mode or secret changed
function admin_hook_edit(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const hook = Hooks.edit(x.cloud, m.id, x.body.hook, x.body);
  if (typeof hook === "string") {
    return admin_error(hook === "Endereço não encontrado." ? 404 : 400, hook);
  }
  const what = x.body.secret === undefined ? "" : hook.secret ? " (segredo trocado)" : " (sem segredo)";
  Admin.log(x.cloud.db, x.me.login, "mudou o endereço de avisos " + Hooks.label(hook) + " de " + m.login + what);
  return admin_json({ hook });
}

// a new token: the old address stops at once
function admin_hook_rotate(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  const hook = m === null ? null : Hooks.get(x.cloud, m.id, x.body.hook);
  const token = m === null ? null : Hooks.rotate(x.cloud, m.id, x.body.hook);
  if (m === null || hook === null || token === null) {
    return admin_error(404, m === null ? UNKNOWN : "Endereço não encontrado.");
  }
  Admin.log(x.cloud.db, x.me.login, "gerou um endereço novo para os avisos " + Hooks.label(hook) + " de " + m.login);
  return admin_json({ hook, path: "/api/hook/" + token });
}

function admin_hook_delete(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  const hook = m === null ? null : Hooks.get(x.cloud, m.id, x.body.hook);
  if (m === null || hook === null || !Hooks.remove(x.cloud, m.id, hook.id)) {
    return admin_error(404, m === null ? UNKNOWN : "Endereço não encontrado.");
  }
  Admin.log(x.cloud.db, x.me.login, "apagou o endereço de avisos " + Hooks.label(hook) + " de " + m.login);
  return admin_json({ ok: true });
}

// a system Elumem reads on a schedule (Pulls.ts): made; the address
// answers, and logs, only masked, its headers only by name
function admin_pull_add(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const pull = Pulls.add(x.cloud, m.id, x.body);
  if (typeof pull === "string") {
    return admin_error(400, pull);
  }
  Admin.log(x.cloud.db, x.me.login, "criou a busca agendada " + Pulls.label(pull) + " de " + m.login);
  return admin_json({ pull });
}

function admin_pull_edit(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const pull = Pulls.edit(x.cloud, m.id, x.body.pull, x.body);
  if (typeof pull === "string") {
    return admin_error(pull === "Busca não encontrada." ? 404 : 400, pull);
  }
  const what = x.body.headers === undefined ? "" : pull.heads.length === 0 ? " (sem cabeçalhos)" : " (cabeçalhos trocados)";
  Admin.log(x.cloud.db, x.me.login, "mudou a busca agendada " + Pulls.label(pull) + " de " + m.login + what);
  return admin_json({ pull });
}

// a read now that changes nothing: how it answered, what the model reads
async function admin_pull_test(x: Call): Promise<Response> {
  const m = Access.member(x.cloud, x.id);
  const got = m === null ? null : await Pulls.test(x.cloud, m.id, x.body.pull);
  return got === null ? admin_error(404, m === null ? UNKNOWN : "Busca não encontrada.") : admin_json(got);
}

// a read now, as if its time came: it may make an event, judged and told
async function admin_pull_run(x: Call): Promise<Response> {
  const m = Access.member(x.cloud, x.id);
  const pull = m === null ? null : Pulls.get(x.cloud, m.id, x.body.pull);
  if (m === null || pull === null) {
    return admin_error(404, m === null ? UNKNOWN : "Busca não encontrada.");
  }
  const came = await Pulls.run(x.cloud, pull.id);
  Admin.log(x.cloud.db, x.me.login, "rodou agora a busca agendada " + Pulls.label(pull) + " de " + m.login);
  return admin_json({ came, pull: Pulls.get(x.cloud, m.id, pull.id) });
}

function admin_pull_delete(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  const pull = m === null ? null : Pulls.get(x.cloud, m.id, x.body.pull);
  if (m === null || pull === null || !Pulls.remove(x.cloud, m.id, pull.id)) {
    return admin_error(404, m === null ? UNKNOWN : "Busca não encontrada.");
  }
  Admin.log(x.cloud.db, x.me.login, "apagou a busca agendada " + Pulls.label(pull) + " de " + m.login);
  return admin_json({ ok: true });
}

function admin_code(x: Call): Response {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const code = Access.issue(x.cloud, x.id, x.me.login);
  Admin.log(x.cloud.db, x.me.login, "gerou um código de acesso para " + m.login);
  return admin_json(code);
}

function admin_revoke(x: Call): Response {
  const sid = x.body.sid ?? null;
  if (sid !== null && (typeof sid !== "string" || !SID.test(sid))) {
    return admin_error(400, "Sessão inválida.");
  }
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const revoked = Access.revoke(x.cloud, x.id, sid);
  admin_kick(x.ctx, x.id, sid === null ? null : sid.toLowerCase());
  Admin.log(x.cloud.db, x.me.login, (sid === null ? "encerrou as sessões de " : "encerrou uma sessão de ") + m.login + " (" + revoked + ")");
  return admin_json({ revoked });
}

async function admin_delete(x: Call): Promise<Response> {
  const m = Access.member(x.cloud, x.id);
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  if (x.body.confirm !== m.login) {
    return admin_error(400, "Para apagar, digite o login exato: " + m.login + ".");
  }
  if (m.id === x.me.id) {
    return admin_error(400, "Você não pode apagar a sua própria conta.");
  }
  if (x.ctx.chats.has(x.id)) {
    Access.revoke(x.cloud, x.id, null);
    admin_kick(x.ctx, x.id, null);
    return admin_error(409, OPEN);
  }
  // the account as upstream closes it (its billing's close is the free
  // one's: Elumem.ts spreads Billing.free)
  const cloud = { ...x.cloud, billing: Billing.free(x.cloud) } as Cloud;
  const user = { id: m.id, name: m.login };
  Cloud.leave(cloud, user);
  const why = await Cloud.close(cloud, user, x.req);
  if (why !== null) {
    return admin_error(409, why);
  }
  fs.rmSync(config.DIR + "/users/" + m.id, { recursive: true, force: true });
  x.ctx.usage.invalidate(m.id);
  Admin.log(x.cloud.db, x.me.login, "apagou o usuário " + m.login + ", com o chat e a memória");
  return admin_json({ ok: true });
}

function admin_settings(x: Call): Response {
  const changes = x.body.changes;
  if (changes === null || typeof changes !== "object" || Array.isArray(changes)) {
    return admin_error(400, "Envie as mudanças em changes: {\"chave\": \"valor\"}.");
  }
  const fcm = (key: string) => (key in changes ? String(changes[key] ?? "") : undefined);
  const sa = fcm("fcm.service_account");
  const gs = fcm("fcm.google_services");
  const pkg = fcm("fcm.package");
  if (sa !== undefined || gs !== undefined || pkg !== undefined) {
    const checked = Push.check(sa, gs, pkg);
    if (!checked.ok) {
      return admin_error(400, checked.errors.join(" "));
    }
  }
  const err = Settings.set(changes, x.me.login);
  if (err !== null) {
    return admin_error(400, err.error);
  }
  if ("limit.default_micros" in changes) {
    x.ctx.usage.invalidate();
  }
  for (const [key, value] of Object.entries(changes)) {
    Admin.log(x.cloud.db, x.me.login, admin_said(key, value));
  }
  return admin_json({ settings: Settings.admin() });
}

async function admin_test(x: Call): Promise<Response> {
  const mode = x.body.mode;
  if (mode !== undefined && mode !== "anthropic" && mode !== "openrouter") {
    return admin_error(400, "Modo inválido: use anthropic ou openrouter.");
  }
  return admin_json(await Provider.test(mode));
}

function admin_push(x: Call): Response {
  const b = x.body;
  const changes: Record<string, string> = {};
  for (const field of ["service_account", "google_services", "package", "style"]) {
    if (b[field] === undefined || b[field] === null) {
      continue;
    }
    if (typeof b[field] !== "string") {
      return admin_error(400, "Valor inválido em " + field + ": envie texto.");
    }
    changes["fcm." + field] = b[field];
  }
  const sa = changes["fcm.service_account"];
  const gs = changes["fcm.google_services"];
  const pkg = changes["fcm.package"];
  if (sa !== undefined || gs !== undefined || pkg !== undefined) {
    const checked = Push.check(sa, gs, pkg);
    if (!checked.ok) {
      return admin_error(400, checked.errors.join(" "));
    }
  }
  const err = Settings.set(changes, x.me.login);
  if (err !== null) {
    return admin_error(400, err.error);
  }
  for (const [key, value] of Object.entries(changes)) {
    Admin.log(x.cloud.db, x.me.login, admin_said(key, value));
  }
  return admin_json({ push: Push.status(x.cloud) });
}

async function admin_push_test(x: Call): Promise<Response> {
  const m = Access.member(x.cloud, String(x.body.user ?? ""));
  if (m === null) {
    return admin_error(404, UNKNOWN);
  }
  const results = await Push.send(x.cloud, m.id, "Elumem", TEST_TEXT);
  Admin.log(x.cloud.db, x.me.login, "enviou um push de teste para " + m.login + " (" + results.filter((r) => r.ok).length + " de " + results.length + " aparelhos)");
  return admin_json({ results });
}

function admin_log(x: Call): Response {
  const n = Number.parseInt(x.url.searchParams.get("limit") ?? "", 10);
  const limit = Number.isFinite(n) ? Math.min(1000, Math.max(1, n)) : 100;
  const log = x.cloud.db.query("select at, by, what from admin_log order by at desc, rowid desc limit ?").all(limit);
  return admin_json({ log });
}

function admin_csv(x: Call): Response {
  const month = x.url.searchParams.get("month") ?? brt_month(Date.now());
  if (!MONTH.test(month)) {
    return admin_error(400, "Mês inválido: use AAAA-MM.");
  }
  return new Response(Usage.csv(x.cloud.db, month), {
    headers: {
      "content-type"        : "text/csv; charset=utf-8",
      "content-disposition" : "attachment; filename=\"elumem-uso-" + month + ".csv\"",
      "cache-control"       : "no-store",
    },
  });
}

// Helpers
// =======

function admin_json(x: unknown, status = 200): Response {
  return Response.json(x, { status, headers: { "cache-control": "no-store" } });
}

function admin_error(status: number, error: string): Response {
  return admin_json({ error }, status);
}

// a POST's JSON object (a Response: why not)
async function admin_body(req: Request): Promise<object | Response> {
  if (!/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
    return admin_error(415, "Envie JSON (content-type: application/json).");
  }
  if (Number(req.headers.get("content-length") ?? 0) > BODY_MAX) {
    return admin_error(413, "Pedido grande demais.");
  }
  const text = await req.text();
  if (text.length > BODY_MAX) {
    return admin_error(413, "Pedido grande demais.");
  }
  if (text.trim() === "") {
    return {};
  }
  try {
    const out = JSON.parse(text);
    if (out !== null && typeof out === "object" && !Array.isArray(out)) {
      return out;
    }
  } catch {}
  return admin_error(400, "JSON inválido.");
}

// the sockets of a user's chat loaded here, of a session (its hash's
// start; null: all), closed
function admin_kick(ctx: Ctx, id: string, sid: string | null): void {
  for (const s of (ctx.chats.get(id)?.socks ?? []) as Iterable<Sock>) {
    const who = s?.data?.who;
    if (sid === null || (typeof who === "string" && who.startsWith(sid))) {
      try {
        s.close(4003, "sessão encerrada");
      } catch (err: any) {
        console.error("admin: close: " + (err?.message ?? err));
      }
    }
  }
}

// the month before 'YYYY-MM'
function admin_prev(month: string): string {
  const [y, m] = month.split("-").map(Number);
  return m === 1 ? y - 1 + "-12" : y + "-" + String(m - 1).padStart(2, "0");
}

function admin_money(micros: number | null): string {
  return micros === null || micros < 0 ? "ilimitado" : "US$ " + (micros / 1e6).toFixed(2).replace(".", ",");
}

function admin_clip(text: string, n = 120): string {
  const flat = text.replace(/\s+/g, " ").trim();
  return flat.length > n ? flat.slice(0, n - 1) + "…" : flat;
}

// what changed on a member, one line each
function admin_changes(was: Member, now: Member): string[] {
  const out: string[] = [];
  const who = now.login;
  if (was.blocked !== now.blocked) {
    out.push((now.blocked ? "bloqueou " : "desbloqueou ") + who);
  }
  if (was.admin !== now.admin) {
    out.push(now.admin ? "tornou " + who + " administrador" : "tirou o administrador de " + who);
  }
  if (was.limit_micros !== now.limit_micros) {
    out.push("mudou o limite mensal de " + who + " para " + (now.limit_micros === null ? "o padrão" : admin_money(now.limit_micros)));
  }
  if (was.name !== now.name) {
    out.push("mudou o nome de " + who + " para " + (now.name === "" ? "(vazio)" : admin_clip(now.name)));
  }
  if (was.note !== now.note) {
    out.push("mudou a nota de " + who);
  }
  return out;
}

// a setting's change, as the log says it (a secret by its hint)
function admin_said(key: string, value: unknown): string {
  const text = value === null || value === undefined ? "" : String(value).trim();
  const key_of = /^key\.(\w+)$/.exec(key);
  if (key_of !== null) {
    const name = KEYS[key_of[1]] ?? key_of[1];
    return text === "" ? "removeu a chave " + name + " do painel" : "trocou a chave " + name + " (" + Settings.mask(text) + ")";
  }
  switch (key) {
    case "provider.mode":
      return "mudou o modo para " + (text === "openrouter" ? "OpenRouter" : "Anthropic direto");
    case "limit.default_micros":
      return "mudou o limite mensal padrão para " + admin_money(text === "" ? null : Number(text));
    case "fcm.service_account": {
      if (text === "") {
        return "removeu a conta de serviço do Firebase";
      }
      const email = admin_parse(text)?.client_email;
      return "enviou a conta de serviço do Firebase" + (typeof email === "string" ? " (" + admin_clip(email) + ")" : "");
    }
    case "fcm.google_services": {
      if (text === "") {
        return "removeu o google-services.json";
      }
      const project = admin_parse(text)?.project_info?.project_id;
      return "enviou o google-services.json" + (typeof project === "string" ? " (projeto " + admin_clip(project) + ")" : "");
    }
  }
  const name = NAMES[key] ?? key;
  return text === "" ? "voltou " + name + " ao padrão" : "mudou " + name + " para " + admin_clip(text);
}

function admin_parse(text: string): any {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}
