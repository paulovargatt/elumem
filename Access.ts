// Access
// ======
// Who may come in. Sign-up is closed: only the admin makes a login (the
// page, Admin.ts; the CLI, Cli.ts; UNII_ADMIN at boot), and a sign-in
// (an emailed link, a terminal's, GitHub's) only finds one (account: an
// unknown or blocked address gets none, so Cloud's /auth answers
// "expired"). A friend gets a one-time access code from the admin and
// types it in the app (POST /api/code), which trades it for a session
// token like any other (Cloud.session; Bearer or the `unii` cookie).
//
// A code is XXXX-XXXX in Crockford's base32 (40 bits), read leniently
// (case, dashes, O for 0, I and L for 1), kept only as its hash, good
// for 7 days and once; a login has one at most (a new one kills the
// old). Guessing is capped before any code is looked at: 5 misses a
// network in 15 minutes; past 50 everyone's in an hour, a network that
// missed in that hour is refused (one with none still gets its try, so a
// few networks' misses can't lock the admin and friends out, and many
// networks get a miss each an hour). A blocked member's code is spent
// and refused. The route takes JSON only (no form can post it from
// another site), of 4 KB at most (it needs no sign-in).
//
// Accounts stay upstream's (`users`: id, email = the login); what Elumem
// adds lives beside them (members: display name, admin, blocked, monthly
// limit, note; session_info: a session's device and when it was last
// seen, marked at most every 5 minutes by any request it signs), cleaned
// by triggers as upstream's rows go, so upstream's inserts and deletes
// work as they are. The admin is UNII_ADMIN (config key `admin`): at the
// first worker's start it is made admin and unblocked, and while it has
// no session a fresh code is printed to the log.

import * as fs from "node:fs";
import type { User } from "./Cloud.ts";
import type { Accounts, Ctx } from "./Elumem.ts";
import { Cloud } from "./Cloud.ts";
import * as config from "./Config.ts";
import { Push } from "./Push.ts";
import { Settings } from "./Settings.ts";
import { BLOCKED } from "./Usage.ts";

// Types
// =====

export type Member = { id: string; login: string; name: string; admin: boolean; blocked: boolean; limit_micros: number | null; note: string; created: number };

// a session of a member's: the first 16 hex of its hash, the device it
// was given to ("" if not by a code), when made and last seen (0: not
// known), its FCM tokens
export type SessionRow = { sid: string; device: string; created: number; last_seen: number; fcm: number };

// a member as the db gives it
type Row = { id: number; login: string; name: string | null; admin: number | null; blocked: number | null; limit_micros: number | null; note: string | null; created: number | null };

// Constants
// =========

// a code's symbols (Crockford's base32: no I, L, O, U)
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

// misses a network may make in a SPAN, and everyone in an HOUR
const NET_FAILS    = 5;
const ALL_FAILS    = 50;
const SPAN         = 15 * 60e3;
const HOUR         = 60 * 60e3;
const DAY          = 864e5;

// how often a session's last_seen is written, at most
const SEEN = 5 * 60e3;

const LOGIN = /^[a-z0-9][a-z0-9._@+-]{1,63}$/;
const SID   = /^[0-9a-f]{16,64}$/;

const NAME_MAX   = 100;
const NOTE_MAX   = 2000;
const DEVICE_MAX = 100;

// /api/code's most body bytes
const BODY_MAX = 4096;

const BAD_CODE  = "Código inválido ou expirado.";
const TOO_MANY  = "Muitas tentativas. Tente de novo em 15 minutos.";
const BAD_LOGIN = "Login inválido: use letras minúsculas, números e . _ @ + -";
const TAKEN     = "Esse login já existe.";
const UNKNOWN   = "Usuário não encontrado.";
const LAST      = "Precisa haver pelo menos um administrador ativo.";

const MEMBER = `select u.id, u.email login, m.name, m.admin, m.blocked, m.limit_micros, m.note, m.created
  from users u left join members m on m.user = u.id`;

// the sessions marked seen here lately, by hash: when
const SEEN_AT = new Map<string, number>();

// Access
// ======

export namespace Access {

  export const SCHEMA = `
create table if not exists members (
  user         integer primary key,
  name         text    not null default '',
  admin        integer not null default 0,
  blocked      integer not null default 0,
  limit_micros integer,
  note         text    not null default '',
  created      integer not null
);
create table if not exists codes (
  hash    text primary key,
  user    integer not null,
  expires integer not null,
  created integer not null,
  by      text not null default ''
);
create index if not exists codes_user on codes (user);
create table if not exists code_fails (net text not null, at integer not null);
create index if not exists code_fails_at on code_fails (net, at);
create table if not exists session_info (
  hash      text primary key,
  user      text not null,
  device    text not null default '',
  created   integer not null,
  last_seen integer not null
);
create index if not exists session_info_user on session_info (user);
create trigger if not exists members_go after delete on users begin
  delete from members where user = old.id;
  delete from codes   where user = old.id;
end;
create trigger if not exists session_info_go after delete on sessions begin
  delete from session_info where hash = old.hash;
end;
`;

  export const CODE_TTL = 7 * DAY;

  // a sign-in's account: found, never made (null: unknown, or blocked)
  export function account(cloud: Accounts, who: string): User | null {
    const sql = "select u.id, u.email from users u left join members m on m.user = u.id where u.email = ? and coalesce(m.blocked, 0) = 0";
    const row = cloud.db.query(sql).get(who) as { id: number; email: string } | null;
    return row === null ? null : { id: String(row.id), name: row.email };
  }

  // /api/code and /api/app (null: neither); a signed-in request's
  // session is marked seen
  export async function http(cloud: Accounts, req: Request, user: User | null, ctx: Ctx): Promise<Response | null> {
    if (user !== null) {
      Access.seen(cloud, Cloud.hash(Cloud.token(req)));
    }
    const path = new URL(req.url).pathname;
    if (path === "/api/code") {
      if (req.method !== "POST") {
        return Response.json({ error: "Use POST." }, { status: 405 });
      }
      const body = await access_body(req);
      if (body instanceof Response) {
        return body;
      }
      const net = Cloud.net(Cloud.ip(req) ?? "");
      const out = Access.redeem(cloud, String(body?.code ?? ""), String(body?.device ?? ""), net);
      if ("error" in out) {
        return Response.json({ error: out.error }, { status: out.status });
      }
      const answer = { token: out.token, user: access_user(out.member), fresh: Access.fresh(out.member.id), night: config.NIGHT };
      if (body?.web !== true) {
        return Response.json(answer);
      }
      const keep = "; Path=/; HttpOnly; SameSite=Lax; Max-Age=31536000" + (config.SITE.startsWith("https:") ? "; Secure" : "");
      return Response.json(answer, { headers: { "set-cookie": "unii=" + out.token + keep } });
    }
    if (path === "/api/app" && req.method === "GET") {
      const s = Settings.get();
      const app = { name: "Elumem", signup: "code", voice: s.voice === "off" ? "device" : "server", push: s.fcm.service_account !== "" && Push.config() !== null };
      if (user === null) {
        return Response.json(app);
      }
      const m = Access.member(cloud, user.id);
      await ctx.usage.balance(user.id);
      const q = ctx.usage.quota(user.id);
      const me = m === null ? { id: user.id, login: user.name, name: user.name, admin: false } : access_user(m);
      return Response.json({ ...app, user: me, quota: { blocked: q.blocked || m?.blocked === true, pct: q.pct }, fresh: Access.fresh(user.id), night: config.NIGHT });
    }
    return null;
  }

  // a user who never wrote: their chat holds at most one entry (the hello;
  // Memory.ts's SLOT is 16 bytes an entry in main.index). The app tells
  // them who Elumem is, once. Any doubt reads as not fresh (no intro)
  export function fresh(user: string): boolean {
    try {
      return fs.statSync(config.DIR + "/users/" + user + "/main.index").size <= 16;
    } catch (err: any) {
      return err?.code === "ENOENT";
    }
  }

  // a session's last_seen, written at most every SEEN (a session made by
  // no code gets its row now)
  export function seen(cloud: Accounts, hash: string, now = Date.now()): void {
    if (now - (SEEN_AT.get(hash) ?? -Infinity) < SEEN) {
      return;
    }
    if (SEEN_AT.size > 10000) {
      SEEN_AT.clear();
    }
    SEEN_AT.set(hash, now);
    try {
      const sql = `insert into session_info (hash, user, device, created, last_seen) select hash, id, '', ?, ? from sessions where hash = ?
        on conflict (hash) do update set last_seen = excluded.last_seen`;
      cloud.db.query(sql).run(now, now, hash);
    } catch (err: any) {
      console.error("access: seen: " + (err?.message ?? err));
    }
  }

  // Members
  // -------

  // lowercase, trimmed, letters, digits and . _ @ + - (an email is fine)
  export function normalize_login(text: string): string | null {
    const login = String(text ?? "").trim().toLowerCase();
    return LOGIN.test(login) ? login : null;
  }

  export function create(cloud: Accounts, x: { login: string; name?: string; admin?: boolean; limit_micros?: number | null; note?: string }): Member | { error: string; status: number } {
    const login = Access.normalize_login(x.login);
    if (login === null) {
      return { error: BAD_LOGIN, status: 400 };
    }
    const f = access_check({ name: x.name, admin: x.admin, limit_micros: x.limit_micros, note: x.note });
    if (typeof f === "string") {
      return { error: f, status: 400 };
    }
    const db = cloud.db;
    const made = db.transaction(() => {
      if (db.query("select 1 from users where email = ?").get(login) !== null) {
        return null;
      }
      const { id } = db.query("insert into users (email) values (?) returning id").get(login) as { id: number };
      db.query("insert or replace into members (user, name, admin, blocked, limit_micros, note, created) values (?, ?, ?, 0, ?, ?, ?)")
        .run(id, f.name ?? "", f.admin ? 1 : 0, f.limit_micros ?? null, f.note ?? "", Date.now());
      return String(id);
    }).immediate();
    return made === null ? { error: TAKEN, status: 409 } : Access.member(cloud, made)!;
  }

  export function member(cloud: Accounts, id: string): Member | null {
    if (!/^\d+$/.test(String(id))) {
      return null;
    }
    const row = cloud.db.query(MEMBER + " where u.id = ?").get(Number(id)) as Row | null;
    return row === null ? null : access_member(row);
  }

  export function members(cloud: Accounts): Member[] {
    return (cloud.db.query(MEMBER + " order by u.id").all() as Row[]).map(access_member);
  }

  // the last active admin may be neither demoted nor blocked
  export function update(cloud: Accounts, id: string, patch: Partial<Pick<Member, "name" | "admin" | "blocked" | "limit_micros" | "note">>): Member | { error: string; status: number } {
    const was = Access.member(cloud, id);
    if (was === null) {
      return { error: UNKNOWN, status: 404 };
    }
    const ok = access_check(patch ?? {});
    if (typeof ok === "string") {
      return { error: ok, status: 400 };
    }
    const db = cloud.db;
    const refused = db.transaction(() => {
      const now = Access.member(cloud, id)!;
      const next = { ...now, ...ok };
      const active = (m: Member) => m.admin && !m.blocked;
      if (active(now) && !active(next)) {
        const others = db.query("select count(*) n from members where admin = 1 and blocked = 0 and user <> ?").get(Number(id)) as { n: number };
        if (others.n === 0) {
          return LAST;
        }
      }
      db.query("insert or ignore into members (user, created) values (?, ?)").run(Number(id), Date.now());
      db.query("update members set name = ?, admin = ?, blocked = ?, limit_micros = ?, note = ? where user = ?")
        .run(next.name, next.admin ? 1 : 0, next.blocked ? 1 : 0, next.limit_micros, next.note, Number(id));
      return null;
    }).immediate();
    return refused !== null ? { error: refused, status: 409 } : Access.member(cloud, id)!;
  }

  export function is_admin(cloud: Accounts, user: User | null): boolean {
    const m = user === null ? null : Access.member(cloud, user.id);
    return m !== null && m.admin && !m.blocked;
  }

  export function display(m: Member): string {
    return m.name || m.login;
  }

  // Codes
  // -----

  // a new code for a member (its others go, and all expired), shown once
  export function issue(cloud: Accounts, id: string, by: string): { code: string; expires: number } {
    if (Access.member(cloud, id) === null) {
      throw new Error(UNKNOWN);
    }
    const bytes = crypto.getRandomValues(new Uint8Array(8));
    const plain = Array.from(bytes, (b) => ALPHABET[b & 31]).join("");
    const now = Date.now();
    const expires = now + Access.CODE_TTL;
    const db = cloud.db;
    db.transaction(() => {
      db.query("delete from codes where user = ? or expires < ?").run(Number(id), now);
      db.query("insert into codes (hash, user, expires, created, by) values (?, ?, ?, ?, ?)").run(Cloud.hash(plain), Number(id), expires, now, by ?? "");
    }).immediate();
    return { code: plain.slice(0, 4) + "-" + plain.slice(4), expires };
  }

  export function pending(cloud: Accounts, id: string): { expires: number } | null {
    const row = cloud.db.query("select max(expires) expires from codes where user = ? and expires >= ?").get(Number(id) || -1, Date.now()) as { expires: number | null };
    return row.expires === null ? null : { expires: row.expires };
  }

  // a code typed as it was: its 8 symbols (null: it can't be one)
  export function normalize_code(text: string): string | null {
    const code = String(text ?? "").toUpperCase().replace(/[^0-9A-Z]/g, "").replace(/O/g, "0").replace(/[IL]/g, "1");
    return code.length === 8 && !code.includes("U") ? code : null;
  }

  // a code traded for a session (spent even if its member is blocked);
  // misses counted by network; past everyone's cap only a network with
  // no miss in the hour may try
  export function redeem(cloud: Accounts, code: string, device: string, net: string): { token: string; member: Member } | { error: string; status: number } {
    const db = cloud.db;
    const now = Date.now();
    const misses = (since: number, of?: string) =>
      (of === undefined
        ? db.query("select count(*) n from code_fails where at >= ?").get(since)
        : db.query("select count(*) n from code_fails where net = ? and at >= ?").get(of, since)) as { n: number };
    if (misses(now - SPAN, net).n >= NET_FAILS) {
      return { error: TOO_MANY, status: 429 };
    }
    if (misses(now - HOUR).n >= ALL_FAILS && misses(now - HOUR, net).n > 0) {
      return { error: TOO_MANY, status: 429 };
    }
    const fail = () => {
      db.query("insert into code_fails (net, at) values (?, ?)").run(net, now);
      return { error: BAD_CODE, status: 400 };
    };
    const plain = Access.normalize_code(code);
    if (plain === null) {
      return fail();
    }
    const name = String(device ?? "").replace(/[\u0000-\u001f\u007f]/g, " ").trim().slice(0, DEVICE_MAX) || "Dispositivo";
    const out = db.transaction((): { token: string; member: Member } | { error: string; status: number } => {
      const row = db.query("delete from codes where hash = ? and expires >= ? returning user").get(Cloud.hash(plain), now) as { user: number } | null;
      const m = row === null ? null : Access.member(cloud, String(row.user));
      if (m === null) {
        return fail();
      }
      if (m.blocked) {
        return { error: BLOCKED, status: 403 };
      }
      const token = Cloud.session(cloud as Cloud, { id: m.id, name: m.login });
      db.query("insert or replace into session_info (hash, user, device, created, last_seen) values (?, ?, ?, ?, ?)").run(Cloud.hash(token), m.id, name, now, now);
      return { token, member: m };
    }).immediate();
    db.query("delete from code_fails where at < ?").run(now - DAY);
    return out;
  }

  // Sessions
  // --------

  export function sessions(cloud: Accounts, id: string): SessionRow[] {
    const sql = `select s.hash, coalesce(i.device, '') device, coalesce(i.created, 0) created, coalesce(i.last_seen, 0) last_seen,
        (select count(*) from fcm_tokens f where f.session = s.hash) fcm
      from sessions s left join session_info i on i.hash = s.hash where s.id = ? order by last_seen desc, created desc`;
    const rows = cloud.db.query(sql).all(String(id)) as Array<{ hash: string } & Omit<SessionRow, "sid">>;
    return rows.map(({ hash, ...r }) => ({ sid: hash.slice(0, 16), ...r }));
  }

  // a member's sessions ended (sid: the one it starts; null: all), how
  // many; triggers drop their info and push tokens
  export function revoke(cloud: Accounts, id: string, sid: string | null): number {
    if (sid === null) {
      return cloud.db.query("delete from sessions where id = ?").run(String(id)).changes;
    }
    const prefix = String(sid).toLowerCase();
    if (!SID.test(prefix)) {
      return 0;
    }
    return cloud.db.query("delete from sessions where id = ? and substr(hash, 1, ?) = ?").run(String(id), prefix.length, prefix).changes;
  }

  // Boot
  // ----

  // UNII_ADMIN made a member, admin and unblocked; with no session, a
  // fresh code printed (the only way in on a new server)
  export function bootstrap(cloud: Accounts): void {
    try {
      const raw = config.config_get("admin", "").trim();
      if (raw === "") {
        console.error("elumem: UNII_ADMIN não definido: ninguém administra este servidor.");
        return;
      }
      const login = Access.normalize_login(raw);
      if (login === null) {
        console.error("elumem: UNII_ADMIN inválido (" + raw + "): ninguém administra este servidor.");
        return;
      }
      const db = cloud.db;
      const id = db.transaction(() => {
        db.query("insert into users (email) values (?) on conflict do nothing").run(login);
        const { id } = db.query("select id from users where email = ?").get(login) as { id: number };
        db.query("insert or ignore into members (user, created) values (?, ?)").run(id, Date.now());
        db.query("update members set admin = 1, blocked = 0 where user = ?").run(id);
        return String(id);
      }).immediate();
      if (db.query("select 1 from sessions where id = ?").get(id) !== null) {
        return;
      }
      const { code } = Access.issue(cloud, id, "");
      console.log("elumem: código de acesso do admin " + login + ": " + code + " (vale 7 dias; use em /admin ou no app)");
    } catch (err: any) {
      console.error("elumem: admin: " + (err?.message ?? err));
    }
  }

}

// Helpers
// =======

function access_member(r: Row): Member {
  return {
    id           : String(r.id),
    login        : r.login,
    name         : r.name ?? "",
    admin        : r.admin === 1,
    blocked      : r.blocked === 1,
    limit_micros : r.limit_micros ?? null,
    note         : r.note ?? "",
    created      : r.created ?? 0,
  };
}

// /api/code's JSON, read to BODY_MAX bytes at most, however sent (a
// Response: why not; a body that isn't an object reads as {})
async function access_body(req: Request): Promise<any> {
  if (!/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
    return Response.json({ error: "Envie JSON (content-type: application/json)." }, { status: 415 });
  }
  const big = Response.json({ error: "Pedido grande demais." }, { status: 413 });
  if (Number(req.headers.get("content-length") ?? 0) > BODY_MAX) {
    return big;
  }
  const parts: Uint8Array[] = [];
  let n = 0;
  if (req.body !== null) {
    const reader = req.body.getReader();
    try {
      for (;;) {
        const { done, value } = await reader.read();
        if (done) {
          break;
        }
        n += value.byteLength;
        if (n > BODY_MAX) {
          reader.cancel().catch(() => {});
          return big;
        }
        parts.push(value);
      }
    } catch {
      return {};
    }
  }
  try {
    const out = JSON.parse(new TextDecoder().decode(Buffer.concat(parts)));
    return out !== null && typeof out === "object" && !Array.isArray(out) ? out : {};
  } catch {
    return {};
  }
}

// what the app is told of a member
function access_user(m: Member): { id: string; login: string; name: string; admin: boolean } {
  return { id: m.id, login: m.login, name: Access.display(m), admin: m.admin };
}

// a patch's fields checked and made plain (a string: why not)
function access_check(x: { name?: unknown; admin?: unknown; blocked?: unknown; limit_micros?: unknown; note?: unknown }): string | Partial<Omit<Member, "id" | "login" | "created">> {
  const out: Partial<Omit<Member, "id" | "login" | "created">> = {};
  if (x.name !== undefined) {
    if (typeof x.name !== "string" || x.name.trim().length > NAME_MAX) {
      return "Nome inválido: até " + NAME_MAX + " caracteres.";
    }
    out.name = x.name.trim();
  }
  for (const key of ["admin", "blocked"] as const) {
    const v = x[key];
    if (v !== undefined) {
      if (v !== true && v !== false && v !== 0 && v !== 1) {
        return "Valor inválido para " + key + ": use true ou false.";
      }
      out[key] = v === true || v === 1;
    }
  }
  if (x.limit_micros !== undefined) {
    const v = x.limit_micros;
    if (v !== null && (typeof v !== "number" || !Number.isSafeInteger(v) || v < -1)) {
      return "Limite inválido: use micro-dólares inteiros (-1 = ilimitado) ou null (padrão).";
    }
    out.limit_micros = v as number | null;
  }
  if (x.note !== undefined) {
    if (typeof x.note !== "string" || x.note.length > NOTE_MAX) {
      return "Nota inválida: até " + NOTE_MAX + " caracteres.";
    }
    out.note = x.note;
  }
  return out;
}
