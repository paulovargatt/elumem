// Push
// ====
// The Android app's pushes, by Firebase Cloud Messaging's HTTP v1 API,
// so a turn's last message reaches a phone with the app closed (Server.ts
// Chat.phone calls fcm, beside upstream's APNs). The admin uploads two
// files (Settings.ts `fcm.*`): the service account, whose key signs a
// JWT (RS256) that Google trades for an hour's access token (kept per
// process till 5 minutes before it ends; refreshes at once share one),
// and google-services.json, whose client identifiers (not secrets) the
// app reads before it signs in (GET /api/push/config, the client picked
// by package). The style `data` (default) leaves the notification to the
// app, which shows it as a conversation with a "Responder" action and
// skips it while the chat is on screen; `notification` lets the system
// show a plain one even when the app's process can't start. A reminder
// come due (Remind.ts; Server.ts Chat.remind) goes as its own type, which
// the app shows apart from the chat's replies, and with no collapse key:
// a phone back online gets each one, not only the last message. A token
// FCM no longer knows is forgotten; a 401 retries once with
// a new access token; the rest is logged. Nothing here throws at its
// caller or leaves a promise unowned (Server.ts Main.unowned).
//
// A phone registers its token signed in (POST /api/push, JSON) against
// its session, in `fcm_tokens` (a side table: upstream's `pushes` and
// its positional insert stay as they are), so a sign-out or a revoke
// drops it (trigger). A token another user's live session holds stays
// theirs (409: one can't take another's phone's pushes); a phone handed
// on works, since the sign-out let it go. A JSON APNs token goes to
// upstream's table; a non-JSON body is upstream's own route, its body
// unread.

import type { Database } from "bun:sqlite";
import * as crypto from "node:crypto";
import type { User } from "./Cloud.ts";
import type { Accounts } from "./Elumem.ts";
import { Cloud } from "./Cloud.ts";
import { Settings } from "./Settings.ts";

// Types
// =====

export type PushResult = { token: string; ok: boolean; status: number; error?: string };

// what a push is: a turn's last message, a reminder come due, an offer
// of Elumem's with its times as data, so the app shows a button for each
// (Offer.ts), or a word to the app that something waits for it to do
// (Hands.ts): that one shows nothing, and an app that doesn't know it
// drops it (no body)
export type PushType = "reply" | "reminder" | "hands" | "offer";

// a service account's fields the sender uses
type Account = { project_id: string; private_key_id: string; private_key: string; client_email: string; token_uri: string };

// an access token kept: whose (key id + email), till when (ms)
type Kept = { key: string; token: string; until: number };

// Constants
// =========

const SCOPE     = "https://www.googleapis.com/auth/firebase.messaging";
const TOKEN_URI = "https://oauth2.googleapis.com/token";
const GRANT     = "urn:ietf:params:oauth:grant-type:jwt-bearer";

// a JWT's life (s); an access token is dropped this long before it ends
// (s); every request's timeout (ms)
const LIFE    = 3600;
const EARLY   = 300;
const TIMEOUT = 10_000;

// a body's most UTF-8 bytes, its ellipsis counted
const BODY_MAX = 1000;

// a reminder's title on the phone
const REMINDER = "Lembrete";

const FCM  = /^[A-Za-z0-9_:\-]{100,4096}$/;
const APNS = /^[0-9a-f]{64,256}$/;

const BAD_TOKEN = "Token de push inválido.";
const NOT_SET   = "Push não configurado.";
const TAKEN     = "Este aparelho já recebe as notificações de outro usuário.";

// the access token kept, and the refresh running, by key
let ACCESS: Kept | null = null;
const PENDING = new Map<string, Promise<string>>();

// Push
// ====

export namespace Push {

  export const SCHEMA = `
create table if not exists fcm_tokens (
  token   text primary key,
  session text not null,
  user    text not null,
  created integer not null,
  seen    integer not null
);
create index if not exists fcm_tokens_user on fcm_tokens (user);
create trigger if not exists fcm_tokens_go after delete on sessions begin
  delete from fcm_tokens where session = old.hash;
end;
`;

  // every request goes out by it (tests replace it)
  export let fetch: typeof globalThis.fetch = ((...a: Parameters<typeof globalThis.fetch>) => globalThis.fetch(...a)) as typeof globalThis.fetch;

  // the files (absent: those set; "": none) checked alone and together:
  // their project, the packages google-services.json has a client for;
  // a file not given is no error (the admin uploads one at a time)
  export function check(service_account?: string, google_services?: string, pkg?: string): { ok: boolean; errors: string[]; project: string | null; packages: string[] } {
    const fcm = Settings.get().fcm;
    const sa = service_account ?? fcm.service_account;
    const gs = google_services ?? fcm.google_services;
    const name = pkg ?? fcm.package;
    const errors: string[] = [];
    let a: string | null = null;
    let b: string | null = null;
    let packages: string[] = [];
    if (sa.trim() !== "") {
      const out = push_account(sa);
      if (typeof out === "string") {
        errors.push(out);
      } else {
        a = out.project_id;
      }
    }
    if (gs.trim() !== "") {
      const out = push_services(gs);
      if (typeof out === "string") {
        errors.push(out);
      } else {
        b = out.project;
        packages = out.packages;
        if (name !== "" && packages.length > 0 && !packages.includes(name)) {
          errors.push("O google-services.json não tem o app " + name + " (tem: " + packages.join(", ") + ").");
        }
      }
    }
    if (a !== null && b !== null && a !== b) {
      errors.push("Os dois arquivos são de projetos Firebase diferentes (" + a + " ≠ " + b + ").");
    }
    return { ok: errors.length === 0, errors, project: a ?? b, packages };
  }

  // the app's Firebase options, from google-services.json (null: none)
  export function config(): object | null {
    const fcm = Settings.get().fcm;
    const out = fcm.google_services === "" ? null : push_services(fcm.google_services);
    if (out === null || typeof out === "string") {
      return null;
    }
    const client = out.json.client.find((c: any) => c?.client_info?.android_client_info?.package_name === fcm.package) ?? out.json.client[0];
    return {
      projectId     : out.project,
      gcmSenderId   : String(out.json.project_info.project_number ?? ""),
      applicationId : String(client?.client_info?.mobilesdk_app_id ?? ""),
      apiKey        : String(client?.api_key?.[0]?.current_key ?? ""),
      storageBucket : String(out.json.project_info.storage_bucket ?? ""),
      version       : new Bun.CryptoHasher("sha256").update(fcm.google_services).digest("hex").slice(0, 12),
    };
  }

  // /api/push (JSON), /api/push/off, /api/push/config (null: none of them,
  // or signed out where one must sign in: upstream answers 401)
  export async function http(cloud: Accounts, req: Request, user: User | null): Promise<Response | null> {
    const path = new URL(req.url).pathname;
    if (path === "/api/push/config" && req.method === "GET") {
      const out = Push.config();
      return out === null ? Response.json({ error: NOT_SET }, { status: 404 }) : Response.json(out, { headers: { "cache-control": "no-cache" } });
    }
    if ((path !== "/api/push" && path !== "/api/push/off") || req.method !== "POST" || user === null) {
      return null;
    }
    if (path === "/api/push" && !/^application\/json\b/i.test(req.headers.get("content-type") ?? "")) {
      return null;
    }
    const body = await req.json().catch(() => ({})) as any;
    const token = typeof body?.token === "string" ? body.token.trim() : "";
    const db = cloud.db;
    if (path === "/api/push/off") {
      db.query("delete from fcm_tokens where token = ? and user = ?").run(token, user.id);
      db.query("delete from pushes where token = ? and user = ?").run(token, user.id);
      return Response.json({ ok: true });
    }
    const session = Cloud.hash(Cloud.token(req));
    const platform = body?.platform ?? "fcm";
    if (platform === "fcm" && FCM.test(token)) {
      const now = Date.now();
      // another user's token moves only once their session is gone
      const sql = `insert into fcm_tokens (token, session, user, created, seen) values (?, ?, ?, ?, ?)
        on conflict (token) do update set session = excluded.session, user = excluded.user, seen = excluded.seen
        where fcm_tokens.user = excluded.user or not exists (select 1 from sessions s where s.hash = fcm_tokens.session)`;
      if (db.query(sql).run(token, session, user.id, now, now).changes === 0) {
        return Response.json({ error: TAKEN }, { status: 409 });
      }
      return Response.json({ ok: true });
    }
    if (platform === "apns" && APNS.test(token)) {
      db.query("insert or replace into pushes (token, session, user) values (?, ?, ?)").run(token, session, user.id);
      return Response.json({ ok: true });
    }
    return Response.json({ error: BAD_TOKEN }, { status: 400 });
  }

  // a message to every phone of the user's, not waited for (Chat.phone,
  // Chat.remind, Offer.push); title: its own, else its type's
  export function fcm(cloud: { db: Database }, user: string, text: string, type: PushType = "reply", more: Record<string, string> = {}, title: string | null = null): void {
    try {
      if (Settings.get().fcm.service_account === "") {
        return;
      }
      Push.send(cloud, user, title ?? (type === "reminder" ? REMINDER : "Elumem"), text, type, more).then(
        (results) => results.filter((r) => !r.ok && r.status === 0).forEach((r) => console.error("push: fcm " + r.token + ": " + r.error)),
        (err) => console.error("push: fcm: " + (err?.message ?? err)),
      );
    } catch (err: any) {
      console.error("push: fcm: " + (err?.message ?? err));
    }
  }

  // a message to every FCM token of the user's, each one's result (the
  // token shown by its last 8)
  export async function send(cloud: { db: Database }, user: string, title: string, body: string, type: PushType = "reply", more: Record<string, string> = {}): Promise<PushResult[]> {
    const db = cloud.db;
    const tokens = (db.query("select token from fcm_tokens where user = ?").all(String(user)) as Array<{ token: string }>).map((r) => r.token);
    if (tokens.length === 0) {
      return [];
    }
    const fcm = Settings.get().fcm;
    const account = fcm.service_account === "" ? NOT_SET : push_account(fcm.service_account);
    if (typeof account === "string") {
      return tokens.map((t) => ({ token: push_hint(t), ok: false, status: 0, error: account }));
    }
    const text = Push.cut(body);
    const results: PushResult[] = [];
    for (const token of tokens) {
      results.push(await push_one(db, account, token, Push.message(token, title, text, fcm.style, type, more)).catch((err: any) => ({ token: push_hint(token), ok: false, status: 0, error: String(err?.message ?? err) })));
    }
    return results;
  }

  export function status(cloud: Accounts): { configured: boolean; project: string | null; client_email: string | null; package: string; style: string; tokens: number; users: number; problems: string[] } {
    const fcm = Settings.get().fcm;
    const checked = Push.check();
    const problems = [...checked.errors];
    if (fcm.service_account === "") {
      problems.push("Falta a conta de serviço (service-account.json).");
    }
    if (fcm.google_services === "") {
      problems.push("Falta o google-services.json.");
    }
    const account = fcm.service_account === "" ? null : push_account(fcm.service_account);
    const counts = cloud.db.query("select count(*) tokens, count(distinct user) users from fcm_tokens").get() as { tokens: number; users: number };
    return {
      configured   : problems.length === 0,
      project      : checked.project,
      client_email : account !== null && typeof account !== "string" ? account.client_email : null,
      package      : fcm.package,
      style        : fcm.style,
      tokens       : counts.tokens,
      users        : counts.users,
      problems,
    };
  }

  // Message
  // -------

  // FCM's message for a token: `notification` shown by the system, else
  // data only; every data value a string. Replies collapse into the last
  // while a phone is away, and share one notification; a reminder does
  // neither (its own tag, by its time), on the app's `reminders` channel.
  // `more`: a reminder's firing (Remind.tag: rid, due, fid), carried as
  // data and made its tag, so one pushed again replaces itself; or an
  // offer's id and times (Offer.push: oid, kind, opts), its tag by its id
  export function message(token: string, title: string, body: string, style: "notification" | "data", type: PushType = "reply", more: Record<string, string> = {}): object {
    const at = String(Date.now());
    if (type === "hands") {
      return { message: { token, data: { type, at }, android: { priority: "HIGH", ttl: "3600s", collapse_key: "elumem-hands" } } };
    }
    const data = { type, title, body, at, ...more };
    const android: any = type === "reply" ? { priority: "HIGH", ttl: "86400s", collapse_key: "elumem" } : { priority: "HIGH", ttl: "86400s" };
    if (style === "data") {
      return { message: { token, data, android } };
    }
    const shown = type === "reply" ? { channel_id: "replies", tag: "elumem-chat" }
      : type === "offer" ? { channel_id: "reminders", tag: "elumem-offer-" + (more.oid ?? at) }
      : { channel_id: "reminders", tag: "elumem-reminder-" + (more.rid === undefined ? at : more.rid + "-" + more.due) };
    android.notification = { ...shown, click_action: "OPEN_CHAT" };
    return { message: { token, notification: { title, body }, data, android } };
  }

  // whitespace made one space, cut to BODY_MAX UTF-8 bytes on a code
  // point, "…" ending what was cut
  export function cut(text: string): string {
    const flat = String(text ?? "").replace(/\s+/g, " ").trim();
    if (Buffer.byteLength(flat) <= BODY_MAX) {
      return flat;
    }
    let out = "";
    let size = 0;
    for (const ch of flat) {
      const n = Buffer.byteLength(ch);
      if (size + n > BODY_MAX - 3) {
        break;
      }
      out += ch;
      size += n;
    }
    return out + "…";
  }

  // OAuth
  // -----

  // a JWT the service account signs, asking for FCM's scope
  export function jwt(a: Account, now = Date.now()): string {
    const b64 = (obj: object) => Buffer.from(JSON.stringify(obj)).toString("base64url");
    const iat = Math.floor(now / 1000);
    const head = b64({ alg: "RS256", typ: "JWT", kid: a.private_key_id }) + "." + b64({ iss: a.client_email, scope: SCOPE, aud: a.token_uri, iat, exp: iat + LIFE });
    const sig = crypto.sign("RSA-SHA256", Buffer.from(head), crypto.createPrivateKey(a.private_key));
    return head + "." + sig.toString("base64url");
  }

  // an access token for the account: kept, or asked for (one ask at once)
  export async function access(a: Account): Promise<string> {
    const key = a.private_key_id + " " + a.client_email;
    if (ACCESS !== null && ACCESS.key === key && Date.now() < ACCESS.until) {
      return ACCESS.token;
    }
    const running = PENDING.get(key);
    if (running !== undefined) {
      return running;
    }
    const ask = push_oauth(a, key).finally(() => PENDING.delete(key));
    PENDING.set(key, ask);
    return ask;
  }

  // the access token kept, forgotten (a 401; tests)
  export function forget(): void {
    ACCESS = null;
  }

}

// Helpers
// =======

async function push_oauth(a: Account, key: string): Promise<string> {
  const body = new URLSearchParams({ grant_type: GRANT, assertion: Push.jwt(a) }).toString();
  const res = await Push.fetch(a.token_uri, { method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" }, body, signal: AbortSignal.timeout(TIMEOUT) });
  const out = await res.json().catch(() => ({})) as any;
  if (!res.ok || typeof out?.access_token !== "string") {
    throw new Error("OAuth do Google falhou (HTTP " + res.status + "): " + (out?.error_description ?? out?.error ?? "sem resposta"));
  }
  const life = Number(out.expires_in) || LIFE;
  ACCESS = { key, token: out.access_token, until: Date.now() + Math.max(0, life - EARLY) * 1000 };
  return out.access_token;
}

// one token's send: a 401 retried once with a fresh access token; a
// token FCM no longer knows deleted
async function push_one(db: Database, a: Account, token: string, msg: object): Promise<PushResult> {
  const url = "https://fcm.googleapis.com/v1/projects/" + encodeURIComponent(a.project_id) + "/messages:send";
  for (let k = 0; ; k++) {
    const bearer = await Push.access(a);
    const res = await Push.fetch(url, { method: "POST", headers: { authorization: "Bearer " + bearer, "content-type": "application/json" }, body: JSON.stringify(msg), signal: AbortSignal.timeout(TIMEOUT) });
    if (res.ok) {
      await res.body?.cancel().catch(() => {});
      return { token: push_hint(token), ok: true, status: res.status };
    }
    const out = await res.json().catch(() => ({})) as any;
    const error = String(out?.error?.message ?? out?.error?.status ?? "HTTP " + res.status);
    if (res.status === 401 && k === 0) {
      if (ACCESS?.token === bearer) {
        ACCESS = null;
      }
      continue;
    }
    if (push_gone(res.status, out)) {
      db.query("delete from fcm_tokens where token = ?").run(token);
    } else {
      console.error("push: fcm " + push_hint(token) + ": HTTP " + res.status + ": " + error);
    }
    return { token: push_hint(token), ok: false, status: res.status, error };
  }
}

// whether FCM's error says the token is no more (or never was)
function push_gone(status: number, out: any): boolean {
  const details: any[] = Array.isArray(out?.error?.details) ? out.error.details : [];
  const codes = details.map((d) => d?.errorCode).filter((c) => typeof c === "string");
  if (status === 404 || codes.includes("UNREGISTERED") || codes.includes("SENDER_ID_MISMATCH")) {
    return true;
  }
  if (status !== 400 || !(codes.includes("INVALID_ARGUMENT") || out?.error?.status === "INVALID_ARGUMENT")) {
    return false;
  }
  const fields = details.flatMap((d) => (Array.isArray(d?.fieldViolations) ? d.fieldViolations : [])).map((v: any) => v?.field);
  return fields.includes("message.token") || /registration token/i.test(String(out?.error?.message ?? ""));
}

function push_hint(token: string): string {
  return "…" + token.slice(-8);
}

// a service account's JSON, checked (a string: what is wrong)
function push_account(text: string): Account | string {
  let j: any;
  try {
    j = JSON.parse(text);
  } catch {
    return "A conta de serviço não é um JSON válido.";
  }
  if (j === null || typeof j !== "object" || Array.isArray(j)) {
    return "A conta de serviço não é um JSON válido.";
  }
  if (j.type !== undefined && j.type !== "service_account") {
    return "Esse arquivo não é uma conta de serviço (type: " + String(j.type) + ").";
  }
  for (const field of ["project_id", "private_key_id", "private_key", "client_email"]) {
    if (typeof j[field] !== "string" || j[field].trim() === "") {
      return "Falta " + field + " na conta de serviço.";
    }
  }
  const uri = typeof j.token_uri === "string" && j.token_uri !== "" ? j.token_uri : TOKEN_URI;
  if (!/^https:\/\//.test(uri)) {
    return "token_uri inválido na conta de serviço.";
  }
  try {
    crypto.createPrivateKey(j.private_key);
  } catch {
    return "A chave privada da conta de serviço não pôde ser lida.";
  }
  return { project_id: j.project_id, private_key_id: j.private_key_id, private_key: j.private_key, client_email: j.client_email, token_uri: uri };
}

// google-services.json, checked (a string: what is wrong)
function push_services(text: string): { json: any; project: string; packages: string[] } | string {
  let j: any;
  try {
    j = JSON.parse(text);
  } catch {
    return "O google-services.json não é um JSON válido.";
  }
  const project = j?.project_info?.project_id;
  if (typeof project !== "string" || project === "") {
    return "Falta project_info.project_id no google-services.json.";
  }
  if (!Array.isArray(j.client) || j.client.length === 0) {
    return "O google-services.json não tem nenhum app (client).";
  }
  const packages = j.client.map((c: any) => c?.client_info?.android_client_info?.package_name).filter((p: unknown) => typeof p === "string");
  return { json: j, project, packages };
}
